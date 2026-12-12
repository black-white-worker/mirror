package com.biaojing.ocr;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

import java.util.List;

/**
 * 预置识别结果（stub）。用于没有 OCR 服务的开发期：
 * 前端字段框选、置信度提示、坐标回显、修正后重算都能真实开发，
 * 但它不是实时识别——返回的 provider 字段会明确写 stub，前端必须提示数据来源。
 */
@Component
@ConditionalOnProperty(name = "app.ocr.provider", havingValue = "stub", matchIfMissing = true)
public class StubOcrProvider implements OcrProvider {

    @Override
    public String providerName() {
        return "stub";
    }

    @Override
    public List<OcrResult.OcrField> recognize(byte[] image, String filename) {
        return List.of(
                new OcrResult.OcrField("net_content", "净含量", "200g", "g", 0.93, 120, 210, 160, 36),
                new OcrResult.OcrField("ingredient_text", "配料表",
                        "小麦粉、白砂糖、植物油、鸡蛋、食用盐、食品添加剂（碳酸氢钠）、零添加防腐剂",
                        null, 0.81, 90, 300, 620, 140),
                new OcrResult.OcrField("production_date", "生产日期", "2027-02-10", null, 0.74, 420, 980, 220, 40),
                new OcrResult.OcrField("energy", "能量", "2100", "kJ", 0.9, 210, 560, 90, 30),
                new OcrResult.OcrField("protein", "蛋白质", "6.5", "g", 0.88, 210, 600, 90, 30),
                new OcrResult.OcrField("fat", "脂肪", "24.0", "g", 0.86, 210, 640, 90, 30),
                new OcrResult.OcrField("carbohydrate", "碳水化合物", "62.0", "g", 0.84, 210, 680, 90, 30),
                new OcrResult.OcrField("sodium", "钠", "320", "mg", 0.89, 210, 720, 90, 30),
                new OcrResult.OcrField("saturated_fat", "饱和脂肪", "9.0", "g", 0.72, 210, 760, 90, 30)
        );
    }
}
