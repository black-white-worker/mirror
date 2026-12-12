package com.biaojing.engine;

import com.biaojing.domain.entity.LabelField;
import com.biaojing.domain.entity.RuleEntity;
import com.biaojing.engine.strategy.EnergyStrategy;
import com.biaojing.engine.strategy.NrvStrategy;
import com.biaojing.enums.CheckStatus;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.io.InputStream;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 三个冻结契约的回归测试：四状态枚举、条件树 JSON、判定结果 DTO。
 * 全部是纯内存单测，不依赖 Spring 容器和数据库，改规则或改求值器后先跑这里。
 * 命令：mvn -q -Dtest=EngineContractTest test
 */
class EngineContractTest {

    private static ObjectMapper json;
    private static RuleExecutor executor;
    private static List<RuleEntity> rules;

    @BeforeAll
    static void init() throws Exception {
        json = new ObjectMapper();
        UnitConverter converter = new UnitConverter();
        StrategyRegistry registry = new StrategyRegistry(List.of(new NrvStrategy(), new EnergyStrategy()));
        executor = new RuleExecutor(json, new ConditionEvaluator(converter, registry));
        rules = loadSampleRules();
    }

    // ------------------------------------------------------------------ 契约一：四状态

    @Test
    @DisplayName("同一标签在 2011 版齐标通过、2025 版因缺糖与饱和脂肪不一致")
    void versionShiftChangesConclusion() {
        EvalContext ctx = ctx(
                field("energy", "1650", "kJ"),
                field("protein", "5.2", "g"),
                field("fat", "10.5", "g"),
                field("carbohydrate", "30.1", "g"),
                field("sodium", "320", "mg"));

        assertThat(run("BJ-NUT-001", 1, ctx).status()).isEqualTo(CheckStatus.PASSED);
        assertThat(run("BJ-NUT-001", 2, ctx).status()).isEqualTo(CheckStatus.MISMATCH);
    }

    @Test
    @DisplayName("字段整体缺失落到 MISSING 分支：文本项判不一致，策略项判信息不足")
    void missingFieldSplitsIntoTwoStates() {
        EvalContext noEnergy = ctx(
                field("protein", "5.2", "g"),
                field("fat", "10.5", "g"),
                field("carbohydrate", "30.1", "g"),
                field("sodium", "320", "mg"));

        RuleExecutor.Executed nut = run("BJ-NUT-001", 1, noEnergy);
        assertThat(nut.status()).isEqualTo(CheckStatus.MISMATCH);
        assertThat(nut.actual()).contains("(缺失)");

        // 钠缺失时 NRV 策略没有含量输入，只能落到“信息不足”，不能让用户以为标签错了
        assertThat(run("BJ-NUT-005", 1, ctx(field("protein", "5.2", "g"))).status())
                .isEqualTo(CheckStatus.INSUFFICIENT);
    }

    // ------------------------------------------------------------------ 契约二：条件树与单位

    @Test
    @DisplayName("320mg 与 0.32g 归一后通过，消除假阳性")
    void unitNormalizationAvoidsFalseMismatch() {
        EvalContext ctx = ctx(
                field("sodium", "320", "mg"),
                field("sodium_nrv", "16", "%"));

        RuleExecutor.Executed r = run("BJ-NUT-005", 1, ctx);
        assertThat(r.status()).isEqualTo(CheckStatus.PASSED);
        assertThat(r.actual()).isEqualTo("16%");

        EvalContext inGram = ctx(
                field("sodium", "0.32", "g"),
                field("sodium_nrv", "16", "%"));
        assertThat(run("BJ-NUT-005", 1, inGram).status()).isEqualTo(CheckStatus.PASSED);
    }

    @Test
    @DisplayName("量纲不一致判需核实，不判不一致")
    void dimensionMismatchIsNeedVerify() {
        RuleEntity r = ruleOf("TMP-DIM", 1, """
                {"type":"CONDITION","op":"GE","field":"sodium","value":"3.2","unit":"mL"}
                """, "钠不低于 3.2mL（故意错量纲）");
        EvalContext ctx = ctx(field("sodium", "320", "mg"));
        RuleExecutor.Executed e = executor.execute(r, ctx);
        assertThat(e.status()).isEqualTo(CheckStatus.NEED_VERIFY);
        assertThat(e.message()).contains("量纲");
    }

    @Test
    @DisplayName("NOT 包裹正则：命中零添加判不一致，未命中判通过")
    void forbiddenWordingViaNot() {
        RuleExecutor.Executed hit = run("BJ-ALG-001", 1,
                ctx(field("ingredient_text", "小麦粉、植物油、白砂糖，零添加防腐剂")));
        assertThat(hit.status()).isEqualTo(CheckStatus.MISMATCH);

        RuleExecutor.Executed clean = run("BJ-ALG-001", 1,
                ctx(field("ingredient_text", "小麦粉、植物油、白砂糖、鸡蛋")));
        assertThat(clean.status()).isEqualTo(CheckStatus.PASSED);
    }

    @Test
    @DisplayName("OR 组：独立致敏提示或配料表命中致敏原都能通过")
    void allergenOrGroup() {
        assertThat(run("BJ-ALG-002", 1, ctx(
                field("allergen_notice", "本品含小麦、蛋、乳制品"),
                field("ingredient_text", "小麦粉、黄油"))).status()).isEqualTo(CheckStatus.PASSED);

        assertThat(run("BJ-ALG-002", 1, ctx(
                field("ingredient_text", "小麦粉、黄油、鸡蛋"))).status()).isEqualTo(CheckStatus.PASSED);
    }

    @Test
    @DisplayName("日期字高 2.5mm 不满足 3mm 下限")
    void fontSizeNumericRule() {
        assertThat(run("BJ-DATE-003", 1, ctx(field("date_font_height_mm", "2.5", "mm"))).status())
                .isEqualTo(CheckStatus.MISMATCH);
        assertThat(run("BJ-DATE-003", 1, ctx(field("date_font_height_mm", "3", "mm"))).status())
                .isEqualTo(CheckStatus.PASSED);
    }

    @Test
    @DisplayName("嵌套 NOT(AND(强调, NOT(定量))) 能识别“强调了但没定量”")
    void nestedNotAndGroup() {
        EvalContext bad = ctx(
                field("emphasis_claim", "精选小麦粉"),
                field("ingredient_text", "小麦粉、黄油"));
        assertThat(run("BJ-CLM-001", 1, bad).status()).isEqualTo(CheckStatus.MISMATCH);

        EvalContext good = ctx(
                field("emphasis_claim", "精选小麦粉"),
                field("quantity_label", "小麦粉添加量 32%"));
        assertThat(run("BJ-CLM-001", 1, good).status()).isEqualTo(CheckStatus.PASSED);
    }

    // ------------------------------------------------------------------ 契约三：策略算子

    @Test
    @DisplayName("能量按 kcal 标示也能反算：238kcal 与 5/10/30 三大营养素一致")
    void energyStrategyHandlesKcal() {
        EvalContext ctx = ctx(
                field("energy", "238", "kcal"),
                field("protein", "5", "g"),
                field("fat", "10", "g"),
                field("carbohydrate", "30", "g"));
        assertThat(run("BJ-NUT-004", 1, ctx).status()).isEqualTo(CheckStatus.PASSED);
    }

    @Test
    @DisplayName("糖没有 NRV 参考值，返回需核实而不是不一致")
    void sugarHasNoNrvReference() {
        RuleEntity r = ruleOf("TMP-SUGAR", 1, """
                {"type":"STRATEGY","strategy":"NRV","field":"sugar"}
                """, "糖无 NRV 参考值");
        EvalContext ctx = ctx(
                field("sugar", "18.5", "g"),
                field("sugar_nrv", "20", "%"));
        RuleExecutor.Executed e = executor.execute(r, ctx);
        assertThat(e.status()).isEqualTo(CheckStatus.NEED_VERIFY);
        assertThat(e.message()).contains("NRV");
    }

    @Test
    @DisplayName("未实现的策略名不报错，落需核实")
    void unknownStrategyIsNeedVerify() {
        RuleEntity r = ruleOf("TMP-X", 1, """
                {"type":"STRATEGY","strategy":"ADDITIVE","field":"ingredient_text"}
                """, "复合配料展开（未实现）");
        RuleExecutor.Executed e = executor.execute(r, ctx(field("ingredient_text", "复配乳化剂")));
        assertThat(e.status()).isEqualTo(CheckStatus.NEED_VERIFY);
        assertThat(e.message()).contains("未实现");
    }

    @Test
    @DisplayName("规则 JSON 损坏时不抛异常，落需核实")
    void brokenRuleJsonDegradesGracefully() {
        RuleEntity r = ruleOf("TMP-BAD", 1, "{not-json", "坏规则");
        RuleExecutor.Executed e = executor.execute(r, ctx());
        assertThat(e.status()).isEqualTo(CheckStatus.NEED_VERIFY);
        assertThat(e.message()).contains("解析失败");
    }

    // ------------------------------------------------------------------ 单位换算单测

    @Test
    @DisplayName("单位换算基准：质量到 g、能量到 kJ、未知单位返回 null")
    void unitConverterBasics() {
        UnitConverter c = new UnitConverter();
        assertThat(c.toGram(new BigDecimal("320"), "mg")).isEqualByComparingTo("0.32");
        assertThat(c.toGram(new BigDecimal("1"), "kg")).isEqualByComparingTo("1000");
        assertThat(c.toKj(new BigDecimal("1"), "kcal")).isEqualByComparingTo("4.184");
        assertThat(c.toKj(new BigDecimal("100"), "g")).isNull();
        assertThat(c.normalize(new BigDecimal("1"), "斤")).isNull();
    }

    @Test
    @DisplayName("低置信度字段不猜结论：EXISTS 命中但置信度不足时落到需核实")
    void lowConfidenceFallsToNeedVerify() {
        LabelField vague = field("food_name", "酥皮桃酥");
        vague.setConfidence(new BigDecimal("0.70"));
        EvalContext ctx = new EvalContext(List.of(vague), new UnitConverter(), "糕点", 0.85);

        RuleEntity exists = ruleOf("T-LOW", 1,
                "{\"type\":\"CONDITION\",\"op\":\"EXISTS\",\"field\":\"food_name\"}", "有食品名称");
        RuleExecutor.Executed executed = executor.execute(exists, ctx);
        assertThat(executed.status()).isEqualTo(CheckStatus.NEED_VERIFY);
        assertThat(executed.trace().getState()).isEqualTo("UNKNOWN");
        assertThat(executed.trace().getReason()).isEqualTo("LOW_CONFIDENCE");

        // 阈值放到 0.6 时同一字段就算可信，规则正常通过
        EvalContext loose = new EvalContext(List.of(vague), new UnitConverter(), "糕点", 0.60);
        assertThat(executor.execute(exists, loose).status()).isEqualTo(CheckStatus.PASSED);
    }

    @Test
    @DisplayName("四状态工厂容错：中英文都能认，未知值降级为信息不足")
    void statusOfFallback() {
        assertThat(CheckStatus.of("passed")).isEqualTo(CheckStatus.PASSED);
        assertThat(CheckStatus.of("不一致")).isEqualTo(CheckStatus.MISMATCH);
        assertThat(CheckStatus.of(" 需核实 ")).isEqualTo(CheckStatus.NEED_VERIFY);
        assertThat(CheckStatus.of(null)).isEqualTo(CheckStatus.INSUFFICIENT);
        assertThat(CheckStatus.of("随便写的")).isEqualTo(CheckStatus.INSUFFICIENT);
    }

    // ------------------------------------------------------------------ 工具

    private static RuleExecutor.Executed run(String ruleCode, int version, EvalContext ctx) {
        RuleEntity rule = rules.stream()
                .filter(r -> ruleCode.equals(r.getRuleCode()) && r.getVersion() != null && r.getVersion() == version)
                .findFirst()
                .orElseThrow(() -> new IllegalStateException("样例规则缺失: " + ruleCode + " v" + version));
        return executor.execute(rule, ctx);
    }

    private static EvalContext ctx(LabelField... fields) {
        return new EvalContext(List.of(fields), new UnitConverter(), "糕点");
    }

    private static LabelField field(String key, String value) {
        return field(key, value, null);
    }

    private static LabelField field(String key, String value, String unit) {
        LabelField f = new LabelField();
        f.setFieldKey(key);
        f.setFieldValue(value);
        f.setUnit(unit);
        f.setConfidence(new BigDecimal("0.97"));
        String digits = value == null ? "" : value.replaceAll("[^0-9.\\-]", "");
        if (!digits.isBlank() && !"-".equals(digits) && !".".equals(digits) && !digits.matches(".*-.*-.*")) {
            try {
                f.setNumericValue(new BigDecimal(digits));
            } catch (NumberFormatException ignore) {
                // 日期之类的文本字段不需要数值
            }
        }
        return f;
    }

    private static RuleEntity ruleOf(String code, int version, String conditionJson, String expectedDesc) {
        RuleEntity r = new RuleEntity();
        r.setRuleCode(code);
        r.setRuleName(code);
        r.setVersion(version);
        r.setConditionJson(conditionJson);
        r.setExpectedDesc(expectedDesc);
        return r;
    }

    private static List<RuleEntity> loadSampleRules() throws Exception {
        try (InputStream in = EngineContractTest.class.getResourceAsStream("/rules/sample-rules.json")) {
            assertThat(in).as("sample-rules.json 必须存在").isNotNull();
            JsonNode root = json.readTree(in);
            List<RuleEntity> list = new ArrayList<>();
            for (JsonNode n : root) {
                RuleEntity r = new RuleEntity();
                r.setRuleCode(text(n, "ruleCode"));
                r.setRuleName(text(n, "ruleName"));
                r.setStandardCode(text(n, "standardCode"));
                r.setStandardVersion(text(n, "standardVersion"));
                r.setClauseNo(text(n, "clauseNo"));
                r.setCheckType(text(n, "checkType"));
                r.setExpectedDesc(text(n, "expectedDesc"));
                r.setHumanText(text(n, "humanText"));
                r.setVersion(n.path("version").asInt(1));
                r.setConditionJson(n.path("condition").toString());
                list.add(r);
            }
            return list;
        }
    }

    private static String text(JsonNode n, String field) {
        JsonNode v = n.get(field);
        return v == null || v.isNull() ? null : v.asText();
    }
}
