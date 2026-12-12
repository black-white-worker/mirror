package com.biaojing.recognition;

import com.biaojing.ocr.OcrProvider;
import com.biaojing.ocr.OcrResult;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;

/**
 * 本地 OCR 适配器：把现有 OcrProvider（HTTP/PaddleOCR 或 stub）的字段结果
 * 归一成 StructuredField，作为云失败后的第二道降级。
 * 坐标从 bboxX/Y/W/H 还原成四点框；没有坐标就留空，不伪造成 (0,0)。
 */
@Component
public class LocalOcrClient implements OcrClient {

    private final OcrProvider provider;
    private final boolean enabled;

    public LocalOcrClient(OcrProvider provider,
                          @Value("${app.recognition.local-enabled:false}") boolean enabled) {
        this.provider = provider;
        this.enabled = enabled;
    }

    @Override
    public String name() {
        return "local:" + provider.providerName();
    }

    @Override
    public boolean enabled() {
        return enabled;
    }

    @Override
    public OcrResponse recognize(byte[] image, String filename, int width, int height) {
        long start = System.currentTimeMillis();
        try {
            List<OcrResult.OcrField> raw = provider.recognize(image, filename);
            List<StructuredField> fields = new ArrayList<>();
            for (OcrResult.OcrField f : raw) {
                fields.add(new StructuredField(f.fieldKey(), f.fieldLabel(), f.fieldValue(),
                        f.fieldValue(), f.unit(), parseNumeric(f.fieldValue()),
                        f.confidence() == null ? 0.5 : f.confidence(), polygon(f)));
            }
            return new OcrResponse(name(), null, System.currentTimeMillis() - start,
                    !fields.isEmpty(), fields.isEmpty() ? "本地 OCR 未返回字段" : null, 0,
                    null, List.of(), List.of(), fields);
        } catch (Exception e) {
            return OcrResponse.failed(name(), 0, "本地 OCR 失败: " + e.getMessage(), null);
        }
    }

    private List<ImageTransform.Point> polygon(OcrResult.OcrField f) {
        if (f.bboxX() == null || f.bboxY() == null || f.bboxW() == null || f.bboxH() == null) {
            return List.of();
        }
        double x = f.bboxX();
        double y = f.bboxY();
        double w = f.bboxW();
        double h = f.bboxH();
        return List.of(new ImageTransform.Point(x, y),
                new ImageTransform.Point(x + w, y),
                new ImageTransform.Point(x + w, y + h),
                new ImageTransform.Point(x, y + h));
    }

    private BigDecimal parseNumeric(String value) {
        if (value == null) {
            return null;
        }
        String cleaned = value.replaceAll("[^0-9.\\-]", "");
        if (cleaned.isBlank() || "-".equals(cleaned) || ".".equals(cleaned)) {
            return null;
        }
        try {
            return new BigDecimal(cleaned);
        } catch (NumberFormatException e) {
            return null;
        }
    }
}
