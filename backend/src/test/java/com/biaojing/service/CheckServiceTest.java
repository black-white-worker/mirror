package com.biaojing.service;

import com.biaojing.common.BizException;
import com.biaojing.common.JudgeSettings;
import com.biaojing.domain.dto.Dtos;
import com.biaojing.domain.entity.CheckResult;
import com.biaojing.domain.entity.Clause;
import com.biaojing.domain.entity.Label;
import com.biaojing.domain.entity.LabelField;
import com.biaojing.domain.entity.RuleEntity;
import com.biaojing.engine.ConditionEvaluator;
import com.biaojing.engine.RuleExecutor;
import com.biaojing.engine.StrategyRegistry;
import com.biaojing.engine.UnitConverter;
import com.biaojing.engine.strategy.EnergyStrategy;
import com.biaojing.engine.strategy.NrvStrategy;
import com.biaojing.mapper.CheckResultMapper;
import com.biaojing.mapper.RuleMapper;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.math.BigDecimal;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 核对主链路的回归测试：四状态计数、条款回填、幂等覆盖、整改模拟不写库。
 * 依赖用 Mockito 挡住，规则求值用真实引擎，测的是"服务怎么用引擎"，不是"引擎怎么算"。
 */
class CheckServiceTest {

    private LabelService labelService;
    private RuleMapper ruleMapper;
    private CheckResultMapper resultMapper;
    private ClauseService clauseService;
    private CheckService checkService;

    private final Label label = label(1L, "L-001", "酥皮桃酥", "糕点");

    @BeforeEach
    void setUp() {
        labelService = mock(LabelService.class);
        ruleMapper = mock(RuleMapper.class);
        resultMapper = mock(CheckResultMapper.class);
        clauseService = mock(ClauseService.class);

        ObjectMapper json = new ObjectMapper();
        UnitConverter converter = new UnitConverter();
        StrategyRegistry registry = new StrategyRegistry(List.of(new NrvStrategy(), new EnergyStrategy()));
        RuleExecutor executor = new RuleExecutor(json, new ConditionEvaluator(converter, registry));

        checkService = new CheckService(labelService, ruleMapper, resultMapper, executor,
                converter, json, new JudgeSettings(0.85, "2027-03-16"), clauseService);

        when(labelService.get(1L)).thenReturn(label);
        when(labelService.fields(1L)).thenReturn(List.of(
                field("food_name", "酥皮桃酥", null),
                field("ingredient_text", "小麦粉、白砂糖、零添加防腐剂", null)));
        when(resultMapper.insert(any(CheckResult.class))).thenReturn(1);
        when(clauseService.index()).thenReturn(clauseIndex());
    }

    @Test
    @DisplayName("check：四状态计数自洽，条款要点按标准号回填，报告带免责声明")
    void checkBuildsReportWithClauseAndNotice() {
        when(ruleMapper.selectEnabledByVersion("2025", "糕点")).thenReturn(List.of(
                rule("R-NAME", "食品名称应有", "4.1", "{\"type\":\"CONDITION\",\"op\":\"EXISTS\",\"field\":\"food_name\"}"),
                rule("R-ALG", "禁用零添加", "4.4",
                        "{\"type\":\"GROUP\",\"op\":\"NOT\",\"children\":[{\"type\":\"CONDITION\",\"op\":\"REGEX\",\"field\":\"ingredient_text\",\"value\":\"(零添加)\"}]}")));

        Dtos.CheckReport report = checkService.check(1L, "2025");

        assertThat(report.total()).isEqualTo(2);
        assertThat(report.passed()).isEqualTo(1);
        assertThat(report.mismatch()).isEqualTo(1);
        assertThat(report.needVerify()).isZero();
        assertThat(report.insufficient()).isZero();
        assertThat(report.issues()).hasSize(1);
        assertThat(report.issues().get(0).ruleCode()).isEqualTo("R-ALG");
        assertThat(report.issues().get(0).clauseText()).contains("零添加");
        assertThat(report.safeNotice()).isEqualTo(CheckService.SAFE_NOTICE);
        assertThat(report.standardVersion()).isEqualTo("2025");

        // 幂等：先删同标签同版本旧结果，再逐条插入
        verify(resultMapper).delete(any());
        verify(resultMapper, times(2)).insert(any(CheckResult.class));
    }

    @Test
    @DisplayName("report：没有历史结果时自动补跑核对，不返回空报告")
    void reportFallsBackToCheck() {
        when(resultMapper.selectList(any())).thenReturn(List.of());
        when(ruleMapper.selectEnabledByVersion(anyString(), anyString())).thenReturn(List.of(
                rule("R-NAME", "食品名称应有", "4.1", "{\"type\":\"CONDITION\",\"op\":\"EXISTS\",\"field\":\"food_name\"}")));

        Dtos.CheckReport report = checkService.report(1L, "2025");

        assertThat(report.total()).isEqualTo(1);
        assertThat(report.passed()).isEqualTo(1);
        verify(resultMapper, times(1)).insert(any(CheckResult.class));
    }

    @Test
    @DisplayName("report：有历史结果时直接读库，不重新执行规则")
    void reportUsesStoredResults() {
        CheckResult stored = new CheckResult();
        stored.setRuleCode("R-NAME");
        stored.setStatus("PASSED");
        stored.setSeverity("ERROR");
        stored.setClauseNo("4.1");
        when(resultMapper.selectList(any())).thenReturn(List.of(stored));
        when(ruleMapper.selectEnabledByVersion(anyString(), anyString())).thenReturn(List.of(
                rule("R-NAME", "食品名称应有", "4.1", "{\"type\":\"CONDITION\",\"op\":\"EXISTS\",\"field\":\"food_name\"}")));

        Dtos.CheckReport report = checkService.report(1L, "2025");

        assertThat(report.total()).isEqualTo(1);
        assertThat(report.passed()).isEqualTo(1);
        verify(resultMapper, never()).insert(any(CheckResult.class));
    }

    @Test
    @DisplayName("rectify：改完能解决就记 solved，全程不写字段表与结论表")
    void rectifyIsReadOnlySimulation() {
        CheckResult beforeName = stored("R-NAME", "PASSED");
        CheckResult beforeAlg = stored("R-ALG", "MISMATCH");
        when(resultMapper.selectList(any())).thenReturn(List.of(beforeName, beforeAlg));
        when(ruleMapper.selectEnabledByVersion("2025", "糕点")).thenReturn(List.of(
                rule("R-NAME", "食品名称应有", "4.1", "{\"type\":\"CONDITION\",\"op\":\"EXISTS\",\"field\":\"food_name\"}"),
                rule("R-ALG", "禁用零添加", "4.4",
                        "{\"type\":\"GROUP\",\"op\":\"NOT\",\"children\":[{\"type\":\"CONDITION\",\"op\":\"REGEX\",\"field\":\"ingredient_text\",\"value\":\"(零添加)\"}]}")));
        when(labelService.previewFields(1L, "ingredient_text", "小麦粉、白砂糖、植物油"))
                .thenReturn(List.of(field("food_name", "酥皮桃酥", null),
                        field("ingredient_text", "小麦粉、白砂糖、植物油", null)));

        Dtos.RectifyResult result = checkService.rectify(1L, "ingredient_text", "小麦粉、白砂糖、植物油", "2025");

        assertThat(result.solved()).extracting(Dtos.IssueView::ruleCode).containsExactly("R-ALG");
        assertThat(result.remaining()).isEmpty();
        assertThat(result.added()).isEmpty();
        assertThat(result.consistent()).isTrue();

        verify(resultMapper, never()).insert(any(CheckResult.class));
        verify(resultMapper, never()).updateById(any(CheckResult.class));
        verify(resultMapper, never()).delete(any());
    }

    @Test
    @DisplayName("firstField：能从嵌套条件树里取出第一个字段，坏 JSON 返回 null")
    void firstFieldWalksNestedTree() {
        assertThat(checkService.firstField(
                "{\"type\":\"GROUP\",\"op\":\"AND\",\"children\":[{\"type\":\"CONDITION\",\"op\":\"EXISTS\",\"field\":\"sugar\"}]}"))
                .isEqualTo("sugar");
        assertThat(checkService.firstField("{\"type\":\"GROUP\",\"op\":\"AND\",\"children\":[]}")).isNull();
        assertThat(checkService.firstField("not-a-json")).isNull();
        assertThat(checkService.firstField(null)).isNull();
    }

    @Test
    @DisplayName("rulesOf：品类为空时按空串传给查询，避免 LIKE '%%' 之外的歧义")
    void rulesOfPassesCategory() {
        when(ruleMapper.selectEnabledByVersion("2025", "")).thenReturn(List.of());
        assertThat(checkService.rulesOf(null, "2025")).isEmpty();
        verify(ruleMapper).selectEnabledByVersion("2025", "");
    }

    @Test
    @DisplayName("explain：该版本没有这条规则时抛 404，而不是返回空轨迹")
    void explainUnknownRuleThrows() {
        when(ruleMapper.selectEnabledByVersion("2025", "糕点")).thenReturn(List.of());
        assertThatThrownBy(() -> checkService.explain("R-X", 1L, "2025"))
                .isInstanceOf(BizException.class)
                .hasMessageContaining("没有规则");
    }

    // ------------------------------------------------------------------ 工具

    private ClauseService.ClauseIndex clauseIndex() {
        Clause c = new Clause();
        c.setStandardCode("GB 7718-2025");
        c.setStandardVersion("2025");
        c.setClauseNo("4.4");
        c.setClauseText("要点摘录：禁止使用「零添加」「不添加」等表述");
        return new ClauseService.ClauseIndex(List.of(c));
    }

    private CheckResult stored(String ruleCode, String status) {
        CheckResult r = new CheckResult();
        r.setLabelId(1L);
        r.setRuleCode(ruleCode);
        r.setStatus(status);
        r.setClauseNo("4.1");
        return r;
    }

    private static Label label(Long id, String no, String name, String category) {
        Label l = new Label();
        l.setId(id);
        l.setLabelNo(no);
        l.setProductName(name);
        l.setCategory(category);
        return l;
    }

    private static RuleEntity rule(String code, String name, String clause, String conditionJson) {
        RuleEntity r = new RuleEntity();
        r.setRuleCode(code);
        r.setRuleName(name);
        r.setStandardCode("GB 7718-2025");
        r.setStandardVersion("2025");
        r.setClauseNo(clause);
        r.setSeverity("ERROR");
        r.setVersion(1);
        r.setEnabled(1);
        r.setConditionJson(conditionJson);
        return r;
    }

    private static LabelField field(String key, String value, String unit) {
        LabelField f = new LabelField();
        f.setFieldKey(key);
        f.setFieldValue(value);
        f.setUnit(unit);
        f.setConfidence(new BigDecimal("0.97"));
        f.setNumericValue(value != null && value.matches("[0-9.]+") ? new BigDecimal(value) : null);
        return f;
    }
}
