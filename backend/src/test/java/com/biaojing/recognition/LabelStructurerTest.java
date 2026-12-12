package com.biaojing.recognition;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 结构化层的回归测试：文字块能否按关键词归到字段，证据框是否随字段一起产出。
 * 这里不测 OCR 准确率，只测“拿到文字块之后有没有拆对、框有没有丢”。
 */
class LabelStructurerTest {

    private final LabelStructurer structurer = new LabelStructurer();
    private final PresetOcrClient preset = new PresetOcrClient(true);

    @Test
    @DisplayName("预置文字块：基础项、日期、保质期、七项营养素全部结构化并带四点框")
    void structuresPresetWords() {
        OcrResponse response = preset.recognize(SyntheticLabels.flatLabel(), "label.jpg", 900, 1200);
        Map<String, StructuredField> fields = structurer.structure(response.words()).stream()
                .collect(Collectors.toMap(StructuredField::fieldKey, f -> f, (a, b) -> a));

        assertThat(fields).containsKeys("net_content", "ingredient_text", "production_date",
                "shelf_life_days", "allergen_notice", "energy", "protein", "fat",
                "carbohydrate", "sodium", "saturated_fat");

        StructuredField ingredient = fields.get("ingredient_text");
        assertThat(ingredient.rawText()).contains("小麦粉").contains("零添加");
        assertThat(ingredient.polygon()).hasSize(4);
        assertThat(ingredient.polygon().get(0).x()).isBetween(0.0, 900.0);
        assertThat(ingredient.polygon().get(2).y()).isBetween(0.0, 1200.0);
        assertThat(ingredient.confidence()).isEqualTo(0.82);

        assertThat(fields.get("saturated_fat").confidence()).isEqualTo(0.72);
        assertThat(fields.get("net_content").fieldValue()).isEqualTo("200g");
        assertThat(fields.get("production_date").fieldValue()).isEqualTo("2027-02-10");
        assertThat(fields.get("shelf_life_days").numericValue().intValue()).isEqualTo(180);
    }

    @Test
    @DisplayName("空文字块：返回空集合，不猜默认值")
    void emptyWords() {
        assertThat(structurer.structure(List.of())).isEmpty();
    }
}
