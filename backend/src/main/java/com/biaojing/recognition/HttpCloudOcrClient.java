package com.biaojing.recognition;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.net.http.HttpTimeoutException;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;
import java.util.Map;

/**
 * 云 OCR 适配器。厂商差异只在这一层消化，上层永远拿到 OcrResponse。
 *
 * <p>约定：POST {endpoint}，请求 {"image":"base64","filename","width","height"}，
 * 响应 {"requestId","words":[{"text","confidence","bbox":[[x,y]...]}],
 * "tables":[{"rows":[["..."]],"bbox":[...]}]}。</p>
 *
 * <p>超时 3 秒、只重试一次；429/额度耗尽不重试，直接交给降级链，
 * 重试只会把额度烧得更快。</p>
 */
@Component
public class HttpCloudOcrClient implements OcrClient {

    private final boolean enabled;
    private final String provider;
    private final String endpoint;
    private final String apiKey;
    private final long timeoutMs;
    private final HttpClient client;
    private final ObjectMapper json = new ObjectMapper();

    public HttpCloudOcrClient(
            @Value("${app.recognition.cloud-enabled:false}") boolean enabled,
            @Value("${app.ocr.cloud.provider:http}") String provider,
            @Value("${app.ocr.cloud.endpoint:}") String endpoint,
            @Value("${app.ocr.cloud.api-key:}") String apiKey,
            @Value("${app.ocr.cloud.timeout-ms:3000}") long timeoutMs) {
        this.enabled = enabled;
        this.provider = provider == null ? "http" : provider.trim();
        this.endpoint = endpoint;
        this.apiKey = apiKey;
        this.timeoutMs = timeoutMs;
        this.client = HttpClient.newBuilder()
                .connectTimeout(Duration.ofMillis(timeoutMs))
                .build();
    }

    @Override
    public String name() {
        return "cloud";
    }

    @Override
    public boolean enabled() {
        // 通用 HTTP 协议只在 provider=http（或未填）时启用；
        // provider=aliyun 时交给 AliyunOcrClient，避免两个云引擎同时抢降级链首位。
        boolean usesHttp = provider.isBlank() || "http".equalsIgnoreCase(provider);
        return enabled && usesHttp && endpoint != null && !endpoint.isBlank();
    }

    @Override
    public OcrResponse recognize(byte[] image, String filename, int width, int height) {
        long start = System.currentTimeMillis();
        String body;
        try {
            body = json.writeValueAsString(Map.of(
                    "image", Base64.getEncoder().encodeToString(image),
                    "filename", filename == null ? "label.jpg" : filename,
                    "width", width,
                    "height", height));
        } catch (Exception e) {
            return OcrResponse.failed(name(), 0, "请求序列化失败: " + e.getMessage(), null);
        }

        HttpResponse<String> response = null;
        Exception last = null;
        for (int attempt = 0; attempt < 2; attempt++) {
            try {
                HttpRequest.Builder builder = HttpRequest.newBuilder()
                        .uri(URI.create(endpoint))
                        .header("Content-Type", "application/json")
                        .timeout(Duration.ofMillis(timeoutMs))
                        .POST(HttpRequest.BodyPublishers.ofString(body));
                if (apiKey != null && !apiKey.isBlank()) {
                    builder.header("X-API-Key", apiKey);
                }
                response = client.send(builder.build(), HttpResponse.BodyHandlers.ofString());
                break;
            } catch (HttpTimeoutException e) {
                last = e;
                // 超时只重试一次；第二次仍超时交给降级
            } catch (Exception e) {
                last = e;
                break;
            }
        }
        if (response == null) {
            return new OcrResponse(name(), null, System.currentTimeMillis() - start, false,
                    "云 OCR 调用失败: " + (last == null ? "未知错误" : last.getMessage()), 0, null,
                    List.of(), List.of(), List.of());
        }

        int status = response.statusCode();
        String raw = response.body();
        if (status == 429) {
            return new OcrResponse(name(), null, System.currentTimeMillis() - start, false,
                    "云 OCR 限流（429），已降级", status, raw, List.of(), List.of(), List.of());
        }
        if (status == 402 || status == 403) {
            return new OcrResponse(name(), null, System.currentTimeMillis() - start, false,
                    "云 OCR 额度不足或无权限，已降级", status, raw, List.of(), List.of(), List.of());
        }
        if (status != 200) {
            return new OcrResponse(name(), null, System.currentTimeMillis() - start, false,
                    "云 OCR 返回 " + status, status, raw, List.of(), List.of(), List.of());
        }
        return parse(raw, start);
    }

    private OcrResponse parse(String raw, long start) {
        try {
            JsonNode root = json.readTree(raw);
            List<OcrWord> words = new ArrayList<>();
            for (JsonNode w : root.path("words")) {
                String text = w.path("text").asText("");
                if (text.isBlank()) {
                    continue;
                }
                List<ImageTransform.Point> poly = polygon(w.path("bbox"), w);
                if (poly.size() != 4) {
                    continue;
                }
                words.add(new OcrWord(text, w.hasNonNull("confidence")
                        ? w.get("confidence").asDouble() : 0.5, poly));
            }
            List<OcrTable> tables = new ArrayList<>();
            for (JsonNode t : root.path("tables")) {
                List<List<String>> rows = new ArrayList<>();
                for (JsonNode row : t.path("rows")) {
                    List<String> cells = new ArrayList<>();
                    for (JsonNode cell : row) {
                        cells.add(cell.asText(""));
                    }
                    rows.add(cells);
                }
                tables.add(new OcrTable(rows, polygon(t.path("bbox"), t)));
            }
            String requestId = root.path("requestId").asText(null);
            return new OcrResponse(name(), requestId, System.currentTimeMillis() - start,
                    !words.isEmpty(), words.isEmpty() ? "云 OCR 未返回文字块" : null, 200, raw,
                    words, tables, List.of());
        } catch (Exception e) {
            return new OcrResponse(name(), null, System.currentTimeMillis() - start, false,
                    "云 OCR 响应解析失败: " + e.getMessage(), 200, raw,
                    List.of(), List.of(), List.of());
        }
    }

    private List<ImageTransform.Point> polygon(JsonNode bbox, JsonNode fallback) {
        List<ImageTransform.Point> points = new ArrayList<>();
        if (bbox.isArray() && bbox.size() >= 4) {
            for (JsonNode p : bbox) {
                if (p.isArray() && p.size() >= 2) {
                    points.add(new ImageTransform.Point(p.get(0).asDouble(), p.get(1).asDouble()));
                }
            }
        } else if (bbox.isObject()) {
            double x = bbox.path("x").asDouble();
            double y = bbox.path("y").asDouble();
            double w = bbox.path("w").asDouble();
            double h = bbox.path("h").asDouble();
            points.add(new ImageTransform.Point(x, y));
            points.add(new ImageTransform.Point(x + w, y));
            points.add(new ImageTransform.Point(x + w, y + h));
            points.add(new ImageTransform.Point(x, y + h));
        } else {
            double x = fallback.path("bboxX").asDouble();
            double y = fallback.path("bboxY").asDouble();
            double w = fallback.path("bboxW").asDouble();
            double h = fallback.path("bboxH").asDouble();
            points.add(new ImageTransform.Point(x, y));
            points.add(new ImageTransform.Point(x + w, y));
            points.add(new ImageTransform.Point(x + w, y + h));
            points.add(new ImageTransform.Point(x, y + h));
        }
        return points;
    }
}
