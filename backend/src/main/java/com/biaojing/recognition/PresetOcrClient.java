package com.biaojing.recognition;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.io.ClassPathResource;
import org.springframework.stereotype.Component;

import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

/**
 * 预置识别结果：没有云 OCR、也没有本地模型时的最后一条“可演示”退路。
 *
 * <p>它不是实时识别，provider 固定为 preset，前端必须显示
 * “当前数据来源：预置结果”。坐标按归一化比例存储，换任何尺寸的图都能对上，
 * 这样坐标映射与人工修正可以先于云服务打通。</p>
 */
@Component
public class PresetOcrClient implements OcrClient {

    private final boolean enabled;
    private final ObjectMapper json = new ObjectMapper();
    private volatile JsonNode cached;

    public PresetOcrClient(@Value("${app.recognition.preset-enabled:true}") boolean enabled) {
        this.enabled = enabled;
    }

    @Override
    public String name() {
        return "preset";
    }

    @Override
    public boolean enabled() {
        return enabled;
    }

    @Override
    public OcrResponse recognize(byte[] image, String filename, int width, int height) {
        long start = System.currentTimeMillis();
        try {
            JsonNode root = preset();
            List<OcrWord> words = new ArrayList<>();
            for (JsonNode w : root.path("words")) {
                String text = w.path("text").asText("");
                if (text.isBlank()) {
                    continue;
                }
                double x = w.path("x").asDouble();
                double y = w.path("y").asDouble();
                double bw = w.path("w").asDouble();
                double bh = w.path("h").asDouble();
                double confidence = w.hasNonNull("confidence") ? w.get("confidence").asDouble() : 0.8;
                words.add(new OcrWord(text, confidence, List.of(
                        new ImageTransform.Point(x * width, y * height),
                        new ImageTransform.Point((x + bw) * width, y * height),
                        new ImageTransform.Point((x + bw) * width, (y + bh) * height),
                        new ImageTransform.Point(x * width, (y + bh) * height))));
            }
            String raw = json.writeValueAsString(root);
            return new OcrResponse(name(), root.path("requestId").asText("preset-local"),
                    System.currentTimeMillis() - start, !words.isEmpty(),
                    words.isEmpty() ? "预置结果为空" : null, 0, raw, words, List.of(), List.of());
        } catch (Exception e) {
            return OcrResponse.failed(name(), 0, "预置结果读取失败: " + e.getMessage(), null);
        }
    }

    private JsonNode preset() throws Exception {
        if (cached == null) {
            synchronized (this) {
                if (cached == null) {
                    try (InputStream in = new ClassPathResource("ocr-preset/default.json").getInputStream()) {
                        cached = json.readTree(new String(in.readAllBytes(), StandardCharsets.UTF_8));
                    }
                }
            }
        }
        return cached;
    }
}
