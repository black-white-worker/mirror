package com.biaojing.engine;

import com.biaojing.domain.entity.LabelField;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 文本字段抽取的回归测试。
 * 这一层是所有入口的地基：粘贴文字、OCR 结果、人工录入最终都靠它变成结构化字段，
 * 拆错一个字段，后面 21 条规则全跟着错。
 */
class TextFieldParserTest {

    private final TextFieldParser parser = new TextFieldParser();

    private static final String FULL_LABEL = """
            酥皮桃酥 净含量：200g
            配料：小麦粉、白砂糖、植物油、鸡蛋、食用盐、食品添加剂（碳酸氢钠）、零添加防腐剂
            生产者：山东泰安某食品有限公司
            生产许可证编号：SC11337010200123
            贮存条件：阴凉干燥处 执行标准：GB/T 20980
            生产日期：2027-02-10 保质期：6个月
            致敏物质提示：含有小麦、蛋类
            营养成分表（每100g）：能量 2100kJ 蛋白质 6.5g 脂肪 24.0g 碳水化合物 62.0g 钠 320mg 饱和脂肪 9.0g
            """;

    private Map<String, LabelField> parse(String text) {
        return parser.parse(text).stream()
                .collect(Collectors.toMap(LabelField::getFieldKey, f -> f, (a, b) -> a));
    }

    @Test
    @DisplayName("整段标签文字：基础项、日期、保质期、七项营养素都能拆出来")
    void parseFullLabel() {
        Map<String, LabelField> f = parse(FULL_LABEL);

        assertThat(f).containsKeys("net_content", "ingredient_text", "production_date",
                "shelf_life_days", "allergen_notice", "energy", "protein", "fat",
                "carbohydrate", "sodium", "saturated_fat");

        assertThat(f.get("net_content").getFieldValue()).isEqualTo("200g");
        assertThat(f.get("net_content").getNumericValue()).isEqualByComparingTo("200");
        assertThat(f.get("net_content").getUnit()).isEqualTo("g");
        assertThat(f.get("ingredient_text").getFieldValue()).contains("小麦粉").contains("碳酸氢钠");
        assertThat(f.get("production_date").getFieldValue()).isEqualTo("2027-02-10");
    }

    @Test
    @DisplayName("保质期换算：6 个月=180 天、1 年=365 天、15 天=15")
    void shelfLifeConversion() {
        assertThat(parse("保质期：6个月").get("shelf_life_days").getNumericValue())
                .isEqualByComparingTo("180");
        assertThat(parse("保质期：1年").get("shelf_life_days").getNumericValue())
                .isEqualByComparingTo("365");
        assertThat(parse("保质期：15天").get("shelf_life_days").getNumericValue())
                .isEqualByComparingTo("15");
    }

    @Test
    @DisplayName("日期归一：2027年2月1日、2027/2/1、2027.2.1 都变成 2027-02-01")
    void dateNormalization() {
        assertThat(parse("生产日期：2027年2月1日").get("production_date").getFieldValue())
                .isEqualTo("2027-02-01");
        assertThat(parse("生产日期：2027/2/1").get("production_date").getFieldValue())
                .isEqualTo("2027-02-01");
        assertThat(parse("生产日期：2027.2.1").get("production_date").getFieldValue())
                .isEqualTo("2027-02-01");
    }

    @Test
    @DisplayName("单位归一：毫升→mL、千克→kg、千卡→kcal")
    void unitNormalization() {
        Map<String, LabelField> ml = parse("净含量：500毫升 配料：水");
        assertThat(ml.get("net_content").getUnit()).isEqualTo("mL");
        assertThat(ml.get("net_content").getFieldValue()).isEqualTo("500mL");

        Map<String, LabelField> kg = parse("净含量：1.5千克 配料：小麦粉");
        assertThat(kg.get("net_content").getUnit()).isEqualTo("kg");

        Map<String, LabelField> kcal = parse("能量 200千卡 蛋白质 1g");
        assertThat(kcal.get("energy").getUnit()).isEqualTo("kcal");
    }

    @Test
    @DisplayName("饱和脂肪不会被脂肪规则吞掉，两者各自独立")
    void saturatedFatIsNotSwallowedByFat() {
        Map<String, LabelField> f = parse("营养成分表：脂肪 24.0g 饱和脂肪 9.0g 碳水化合物 62.0g");
        assertThat(f.get("fat").getNumericValue()).isEqualByComparingTo("24.0");
        assertThat(f.get("saturated_fat").getNumericValue()).isEqualByComparingTo("9.0");
        assertThat(f.get("carbohydrate").getNumericValue()).isEqualByComparingTo("62.0");
    }

    @Test
    @DisplayName("糖单独识别，不能把「碳水化合物」里的糖字当糖含量")
    void sugarIsSeparateFromCarbohydrate() {
        Map<String, LabelField> withSugar = parse("碳水化合物 62.0g 糖 2.1g");
        assertThat(withSugar.get("sugar").getNumericValue()).isEqualByComparingTo("2.1");

        Map<String, LabelField> noSugar = parse("碳水化合物 62.0g");
        assertThat(noSugar).doesNotContainKey("sugar");
    }

    @Test
    @DisplayName("强调用语按原文片段记录，置信度 0.95")
    void emphasisClaimIsCaptured() {
        LabelField claim = parse("配料：小麦粉、零添加防腐剂").get("emphasis_claim");
        assertThat(claim.getFieldValue()).isEqualTo("零添加防腐剂");
        assertThat(claim.getConfidence()).isEqualByComparingTo(new BigDecimal("0.95"));
    }

    @Test
    @DisplayName("空文本与残片不抛异常：拆不出的字段就是没有，交给规则判「信息不足」")
    void blankAndPartialText() {
        assertThat(parser.parse(null)).isEmpty();
        assertThat(parser.parse("   ")).isEmpty();
        assertThat(parse("只有一句产品介绍，没有任何标签要素")).isEmpty();

        Map<String, LabelField> partial = parse("配料：水、白砂糖");
        assertThat(partial).containsOnlyKeys("ingredient_text");
    }
}
