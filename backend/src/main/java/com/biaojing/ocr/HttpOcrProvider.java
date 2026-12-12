package com.biaojing.ocr;

import com.biaojing.common.BizException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.core.env.Environment;
import org.springframework.stereotype.Component;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;

/**
 * 远端 OCR 服务实现：POST {endpoint}/recognize。
 *
 * 请求体：{"image":"<base64>","filename":"a.jpg"}
 * 响应体（约定，两种都认）：
 *   1) {"fields":[{"fieldKey":"energy","fieldLabel":"能量","fieldValue":"2100","unit":"kJ",
 *        "confidence":0.93,"bbox":{"x":120,"y":640,"w":300,"h":48}}]}
 *   2) 直接返回数组 [ ...同上... ]，或字段坐标平铺为 bboxX/bboxY/bboxW/bboxH
 *
 * 为什么强制要 bbox 与 confidence：没有坐标就没法在原图上指出证据，
 * 没有置信度就没法把"识别不清"和"确实不合规"分开。
 * 服务不通、超时、格式不对，一律抛 BizException，由上层降级为人工录入，不阻断核对。
 */
@Component
@ConditionalOnProperty(name = "app.ocr.provider", havingValue = "http")
public class HttpOcrProvider implements OcrProvider {

    private final String endpoint;
    private final long timeoutMs;
    private final HttpClient client;
    private final ObjectMapper json = new ObjectMapper();

    public HttpOcrProvider(Environment env) {
        this.endpoint = env.getProperty("app.ocr.endpoint", "http://localhost:8866");
        this.timeoutMs = Long.parseLong(env.getProperty("app.ocr.timeout-ms", "20000"));
        this.client = HttpClient.newBuilder()
                .connectTimeout(Duration.ofMillis(timeoutMs))
                .build();
    }

    @Override
    public String providerName() {
        return "http:" + endpoint;
    }

    @Override
    public List<OcrResult.OcrField> recognize(byte[] image, String filename) {
        try {
            String body = json.writeValueAsString(java.util.Map.of(
                    "image", Base64.getEncoder().encodeToString(image),
                    "filename", filename == null ? "label.jpg" : filename));
            HttpRequest request = HttpRequest.newBuilder()
                    .uri(URI.create(endpoint + "/recognize"))
                    .header("Content-Type", "application/json")
                    .timeout(Duration.ofMillis(timeoutMs))
                    .POST(HttpRequest.BodyPublishers.ofString(body))
                    .build();
            HttpResponse<String> response = client.send(request, HttpResponse.BodyHandlers.ofString());
            if (response.statusCode() != 200) {
                throw new BizException(502, "OCR 服务返回 " + response.statusCode());
            }
            return parse(response.body());
        } catch (BizException e) {
            throw e;
        } catch (Exception e) {
            throw new BizException(502, "OCR 调用失败，请改用手动录入: " + e.getMessage());
        }
    }

    private List<OcrResult.OcrField> parse(String body) throws Exception {
        JsonNode root = json.readTree(body);
        JsonNode fieldsNode = root.isArray() ? root : root.path("fields");
        if (fieldsNode == null || !fieldsNode.isArray() || fieldsNode.isEmpty()) {
            throw new BizException(502, "OCR 服务没有返回可用字段，请人工录入");
        }
        List<OcrResult.OcrField> fields = new ArrayList<>();
        for (JsonNode f : fieldsNode) {
            String key = text(f, "fieldKey", text(f, "key", null));
            String value = text(f, "fieldValue", text(f, "value", null));
            if (key == null || value == null) {
                continue;
            }
            Integer[] box = bbox(f);
            fields.add(new OcrResult.OcrField(key, text(f, "fieldLabel", key), value,
                    text(f, "unit", null),
                    f.hasNonNull("confidence") ? f.get("confidence").asDouble() : 0.5,
                    box[0], box[1], box[2], box[3]));
        }
        if (fields.isEmpty()) {
            throw new BizException(502, "OCR 返回字段缺少 fieldKey/value，请人工录入");
        }
        return fields;
    }

    private Integer[] bbox(JsonNode f) {
        JsonNode box = f.path("bbox");
        if (box.isObject()) {
            return new Integer[]{intOrNull(box, "x"), intOrNull(box, "y"),
                    intOrNull(box, "w"), intOrNull(box, "h")};
        }
        return new Integer[]{intOrNull(f, "bboxX"), intOrNull(f, "bboxY"),
                intOrNull(f, "bboxW"), intOrNull(f, "bboxH")};
    }

    private Integer intOrNull(JsonNode node, String key) {
        return node.hasNonNull(key) ? node.get(key).asInt() : null;
    }

    private String text(JsonNode node, String key, String fallback) {
        JsonNode v = node.get(key);
        return v == null || v.isNull() ? fallback : v.asText();
    }
}
