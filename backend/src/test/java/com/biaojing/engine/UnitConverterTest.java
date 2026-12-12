package com.biaojing.engine;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 量纲归一的回归测试。
 * 这里是"320mg 与 0.32g 不该判不一致"的唯一保证，也是假阳性最容易被引入的地方。
 */
class UnitConverterTest {

    private final UnitConverter converter = new UnitConverter();

    @Test
    @DisplayName("质量：mg/kg/g 统一到 g")
    void massToGram() {
        assertThat(converter.toGram(new BigDecimal("320"), "mg")).isEqualByComparingTo("0.32");
        assertThat(converter.toGram(new BigDecimal("320"), "毫克")).isEqualByComparingTo("0.32");
        assertThat(converter.toGram(new BigDecimal("1"), "kg")).isEqualByComparingTo("1000");
        assertThat(converter.toGram(new BigDecimal("1"), "千克")).isEqualByComparingTo("1000");
        assertThat(converter.toGram(new BigDecimal("1"), "ug")).isEqualByComparingTo("0.000001");
        assertThat(converter.toGram(new BigDecimal("12.5"), "g")).isEqualByComparingTo("12.5");
    }

    @Test
    @DisplayName("能量：kcal 按 4.184 折算成 kJ，g 不能当能量")
    void energyToKj() {
        assertThat(converter.toKj(new BigDecimal("100"), "kcal")).isEqualByComparingTo("418.4");
        assertThat(converter.toKj(new BigDecimal("100"), "千卡")).isEqualByComparingTo("418.4");
        assertThat(converter.toKj(new BigDecimal("100"), "大卡")).isEqualByComparingTo("418.4");
        assertThat(converter.toKj(new BigDecimal("100"), "g")).isNull();
    }

    @Test
    @DisplayName("体积：mL/L 统一到 mL，且不和质量混算")
    void volumeToMl() {
        assertThat(converter.toMl(new BigDecimal("1"), "L")).isEqualByComparingTo("1000");
        assertThat(converter.toMl(new BigDecimal("500"), "毫升")).isEqualByComparingTo("500");
        assertThat(converter.toMl(new BigDecimal("100"), "g")).isNull();
    }

    @Test
    @DisplayName("无量纲与长度各自成维：% 是 PERCENT，mm 是 LENGTH")
    void percentAndLength() {
        UnitConverter.Normalized percent = converter.normalize(new BigDecimal("5"), "%");
        assertThat(percent.dimension()).isEqualTo("PERCENT");
        assertThat(percent.value()).isEqualByComparingTo("5");

        UnitConverter.Normalized mm = converter.normalize(new BigDecimal("3"), "毫米");
        assertThat(mm.dimension()).isEqualTo("LENGTH");

        assertThat(converter.normalize(new BigDecimal("3"), "mm").dimension()).isEqualTo("LENGTH");
    }

    @Test
    @DisplayName("缺单位按 NONE 处理，未知单位返回 null（让规则降级为需核实，而不是猜）")
    void noneAndUnknown() {
        assertThat(converter.normalize(new BigDecimal("3"), null).dimension()).isEqualTo("NONE");
        assertThat(converter.normalize(new BigDecimal("3"), "  ").dimension()).isEqualTo("NONE");
        assertThat(converter.normalize(new BigDecimal("3"), "斤")).isNull();
        assertThat(converter.normalize(null, "g")).isNull();
    }

    @Test
    @DisplayName("单位大小写与空格容错：mL / Kj / 毫 克 都能认")
    void caseAndSpaceTolerance() {
        assertThat(converter.toMl(new BigDecimal("1"), "mL")).isEqualByComparingTo("1");
        assertThat(converter.toMl(new BigDecimal("1"), "L")).isEqualByComparingTo("1000");
        assertThat(converter.toKj(new BigDecimal("1"), "Kj")).isEqualByComparingTo("1");
        assertThat(converter.toGram(new BigDecimal("1"), " mg ")).isEqualByComparingTo("0.001");
        assertThat(converter.toGram(new BigDecimal("1"), "毫 克")).isEqualByComparingTo("0.001");
    }
}
