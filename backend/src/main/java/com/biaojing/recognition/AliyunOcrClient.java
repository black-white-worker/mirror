package com.biaojing.recognition;

import com.aliyun.ocr_api20210707.Client;
import com.aliyun.ocr_api20210707.models.RecognizeGeneralRequest;
import com.aliyun.ocr_api20210707.models.RecognizeGeneralResponse;
import com.aliyun.ocr_api20210707.models.RecognizeGeneralResponseBody;
import com.aliyun.teautil.models.RuntimeOptions;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.io.ByteArrayInputStream;
import java.util.ArrayList;
import java.util.List;

/**
 * 阿里云 OCR（RecognizeGeneral）适配器。
 *
 * <p>阿里云没有“一个 API Key”这种调用方式：必须用 AccessKey ID/Secret 做签名，
 * 请求体和返回结构也和 {@link HttpCloudOcrClient} 的通用约定不同。本类把差异
 * 全部收在这一层，上层仍然只拿到 {@link OcrResponse}。</p>
 *
 * <p>开关与凭据：{@code app.recognition.cloud-enabled=true}、
 * {@code app.ocr.cloud.provider=aliyun}、AccessKey ID/Secret 三项同时满足才启用。
 * 只填 key 不选 provider 不会误调，避免“以为在调阿里云、实际走了预置”。</p>
 *
 * <p>阿里云返回的 {@code data} 是一个 JSON 字符串，文字块在
 * {@code prism_wordsInfo}，每块含 {@code word}、{@code prob}（0-100）和
 * {@code pos}（左上、右上、右下、左下四个点）。这里统一转成 0-1 置信度与
 * 四点坐标，坐标仍由 {@link ImageTransform} 按处理链反算回原图。</p>
 */
@Component
public class AliyunOcrClient implements OcrClient {

    private static final String PROVIDER = "cloud:aliyun";
    private static final String DEFAULT_REGION = "cn-hangzhou";
    private static final ObjectMapper JSON = new ObjectMapper();

    private final boolean enabled;
    private final String provider;
    private final String accessKeyId;
    private final String accessKeySecret;
    private final String endpoint;
    private final String regionId;
    private final int timeoutMs;

    private volatile Client client;

    public AliyunOcrClient(
            @Value("${app.recognition.cloud-enabled:false}") boolean enabled,
            @Value("${app.ocr.cloud.provider:http}") String provider,
            @Value("${app.ocr.cloud.access-key-id:}") String accessKeyId,
            @Value("${app.ocr.cloud.access-key-secret:}") String accessKeySecret,
            @Value("${app.ocr.cloud.endpoint:}") String endpoint,
            @Value("${app.ocr.cloud.region-id:cn-hangzhou}") String regionId,
            @Value("${app.ocr.cloud.timeout-ms:3000}") long timeoutMs) {
        this.enabled = enabled;
        this.provider = provider == null ? "" : provider.trim();
        this.accessKeyId = accessKeyId == null ? "" : accessKeyId.trim();
        this.accessKeySecret = accessKeySecret == null ? "" : accessKeySecret.trim();
        this.endpoint = endpoint == null ? "" : endpoint.trim();
        this.regionId = regionId == null || regionId.isBlank() ? DEFAULT_REGION : regionId.trim();
        this.timeoutMs = (int) Math.max(500, Math.min(timeoutMs, 30_000));
    }

    @Override
    public String name() {
        return PROVIDER;
    }

    @Override
    public boolean enabled() {
        return enabled
                && "aliyun".equalsIgnoreCase(provider)
                && !accessKeyId.isBlank()
                && !accessKeySecret.isBlank();
    }

    @Override
    public OcrResponse recognize(byte[] image, String filename, int width, int height) {
        long start = System.currentTimeMillis();
        if (!enabled()) {
            return OcrResponse.failed(PROVIDER, 0,
                    "阿里云 OCR 未启用：需要 CLOUD_OCR_PROVIDER=aliyun 且配置 AccessKey ID/Secret", null);
        }

        try {
            RecognizeGeneralRequest request = new RecognizeGeneralRequest()
                    .setBody(new ByteArrayInputStream(image));
            RuntimeOptions options = new RuntimeOptions()
                    .setConnectTimeout(timeoutMs)
                    .setReadTimeout(timeoutMs);
            RecognizeGeneralResponse response = client().recognizeGeneralWithOptions(request, options);
            int status = response.getStatusCode() == null ? 0 : response.getStatusCode();
            RecognizeGeneralResponseBody body = response.getBody();
            String requestId = body == null ? null : body.getRequestId();
            String raw = body == null ? null : body.getData();

            if (status != 200) {
                String message = body != null && body.getMessage() != null && !body.getMessage().isBlank()
                        ? body.getMessage() : "HTTP " + status;
                return failed(requestId, status, "阿里云 OCR 返回 " + status + "：" + message, raw);
            }
            if (body == null) {
                return failed(requestId, status, "阿里云 OCR 返回空响应体", null);
            }
            String code = body.getCode();
            if (code != null && !code.isBlank()
                    && !"200".equals(code) && !"OK".equalsIgnoreCase(code)) {
                String message = body.getMessage() == null || body.getMessage().isBlank() ? code : body.getMessage();
                return failed(requestId, status, "阿里云 OCR 返回 " + code + "：" + message, raw);
            }
            if (raw == null || raw.isBlank()) {
                return failed(requestId, status, "阿里云 OCR 未返回 data", null);
            }
            return parseData(requestId, raw, System.currentTimeMillis() - start, status);
        } catch (Exception e) {
            return OcrResponse.failed(PROVIDER, 0,
                    "阿里云 OCR 调用失败：" + (e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage()),
                    null);
        }
    }

    /**
     * 解析阿里云 {@code Data} 字段。独立成包级方法，测试不需要发网络请求。
     */
    static OcrResponse parseData(String requestId, String raw, long elapsedMs, int status) {
        try {
            JsonNode root = JSON.readTree(raw);
            // SDK 的 data 正常是 JSON 字符串；个别网关会二次转义，这里兜一层。
            if (root.isTextual()) {
                root = JSON.readTree(root.asText());
            }

            JsonNode wordNodes = root.path("prism_wordsInfo");
            if (!wordNodes.isArray()) {
                wordNodes = root.path("words");
            }

            List<OcrWord> words = new ArrayList<>();
            for (JsonNode node : wordNodes) {
                String text = textOf(node);
                if (text.isBlank()) {
                    continue;
                }
                List<ImageTransform.Point> polygon = polygon(node.path("pos"), node);
                if (polygon.size() != 4) {
                    continue;
                }
                words.add(new OcrWord(text, confidenceOf(node), polygon));
            }

            boolean success = !words.isEmpty();
            return new OcrResponse(PROVIDER, requestId, elapsedMs, success,
                    success ? null : "阿里云 OCR 未返回可用文字块",
                    status, raw, words, List.of(), List.of());
        } catch (Exception e) {
            return new OcrResponse(PROVIDER, requestId, elapsedMs, false,
                    "阿里云 OCR 响应解析失败：" + e.getMessage(), status, raw,
                    List.of(), List.of(), List.of());
        }
    }

    private static String textOf(JsonNode node) {
        if (node.hasNonNull("word")) {
            return node.get("word").asText("").trim();
        }
        if (node.hasNonNull("text")) {
            return node.get("text").asText("").trim();
        }
        return "";
    }

    /**
     * 阿里云 prob 是 0-100 的整数；本地/通用接口可能是 0-1。
     * 统一成 0-1，低于 {@code app.check.confidence-threshold} 时由业务层提示人工确认。
     */
    private static double confidenceOf(JsonNode node) {
        double value = node.hasNonNull("prob")
                ? node.get("prob").asDouble(0.5)
                : node.path("confidence").asDouble(0.5);
        if (value > 1.0) {
            value /= 100.0;
        }
        return Math.max(0.0, Math.min(1.0, value));
    }

    /**
     * pos 是四点多边形；如果厂商只给 x/y/w/h，则退化成轴对齐矩形。
     * 没有可靠坐标就不产出该文字块，宁可少识别，也不把证据框画错。
     */
    private static List<ImageTransform.Point> polygon(JsonNode pos, JsonNode fallback) {
        List<ImageTransform.Point> points = new ArrayList<>();
        if (pos.isArray()) {
            for (JsonNode p : pos) {
                if (p.isArray() && p.size() >= 2) {
                    points.add(new ImageTransform.Point(p.get(0).asDouble(), p.get(1).asDouble()));
                } else if (p.hasNonNull("x") && p.hasNonNull("y")) {
                    points.add(new ImageTransform.Point(p.get("x").asDouble(), p.get("y").asDouble()));
                }
            }
        }
        if (points.size() >= 4) {
            return points.subList(0, 4);
        }

        if (fallback.hasNonNull("x") && fallback.hasNonNull("y")
                && fallback.hasNonNull("width") && fallback.hasNonNull("height")) {
            double x = fallback.get("x").asDouble();
            double y = fallback.get("y").asDouble();
            double w = fallback.get("width").asDouble();
            double h = fallback.get("height").asDouble();
            return List.of(
                    new ImageTransform.Point(x, y),
                    new ImageTransform.Point(x + w, y),
                    new ImageTransform.Point(x + w, y + h),
                    new ImageTransform.Point(x, y + h));
        }
        return List.of();
    }

    private static OcrResponse failed(String requestId, int status, String error, String raw) {
        return new OcrResponse(PROVIDER, requestId, 0, false, error, status, raw,
                List.of(), List.of(), List.of());
    }

    private Client client() throws Exception {
        Client current = client;
        if (current != null) {
            return current;
        }
        synchronized (this) {
            if (client == null) {
                String host = endpoint.isBlank()
                        ? "ocr-api." + regionId + ".aliyuncs.com"
                        : endpoint.replaceFirst("^https?://", "").replaceAll("/+$", "");
                String protocol = endpoint.startsWith("http://") ? "http" : "https";
                client = new Client(new com.aliyun.teaopenapi.models.Config()
                        .setAccessKeyId(accessKeyId)
                        .setAccessKeySecret(accessKeySecret)
                        .setEndpoint(host)
                        .setRegionId(regionId)
                        .setProtocol(protocol)
                        .setConnectTimeout(timeoutMs)
                        .setReadTimeout(timeoutMs));
            }
            return client;
        }
    }
}
