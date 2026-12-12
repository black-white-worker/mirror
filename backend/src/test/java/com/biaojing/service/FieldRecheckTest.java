package com.biaojing.service;

import com.biaojing.common.JudgeSettings;
import com.biaojing.domain.dto.Dtos;
import com.biaojing.domain.entity.CheckResult;
import com.biaojing.domain.entity.Label;
import com.biaojing.domain.entity.LabelField;
import com.biaojing.domain.entity.RuleEntity;
import com.biaojing.engine.EvalContext;
import com.biaojing.engine.RuleExecutor;
import com.biaojing.engine.UnitConverter;
import com.biaojing.enums.CheckStatus;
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
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 人工修正后的局部重算：只允许动依赖该字段的规则。
 * 全量重跑会把没改过的规则也刷一遍，历史报告与实验数据都会失真。
 */
class FieldRecheckTest {

    private LabelService labelService;
    private RuleMapper ruleMapper;
    private CheckResultMapper resultMapper;
    private RuleExecutor executor;
    private CheckService service;

    private final Label label = label();
    private final RuleEntity sugarRule = rule("R-SUGAR", "糖不得超过 10g", "sugar");
    private final RuleEntity fatRule = rule("R-FAT", "脂肪必须标注", "fat");

    @BeforeEach
    void setUp() {
        labelService = mock(LabelService.class);
        ruleMapper = mock(RuleMapper.class);
        resultMapper = mock(CheckResultMapper.class);
        executor = mock(RuleExecutor.class);
        service = new CheckService(labelService, ruleMapper, resultMapper, executor,
                new UnitConverter(), new ObjectMapper(),
                new JudgeSettings(0.85, "2027-03-16"), mock(ClauseService.class));

        when(labelService.get(1L)).thenReturn(label);
        when(ruleMapper.selectEnabledByVersion("2025", "糕点")).thenReturn(List.of(sugarRule, fatRule));
        when(labelService.fields(1L)).thenReturn(List.of(
                field("sugar", "12", "g"), field("fat", "24", "g")));
        when(labelService.updateField(eq(1L), eq("sugar"), eq("12"))).thenReturn(field("sugar", "12", "g"));

        when(executor.execute(any(RuleEntity.class), any(EvalContext.class))).thenAnswer(inv -> {
            RuleEntity rule = inv.getArgument(0, RuleEntity.class);
            CheckStatus status = "R-SUGAR".equals(rule.getRuleCode())
                    ? CheckStatus.MISMATCH : CheckStatus.PASSED;
            return new RuleExecutor.Executed(status, "12", "10", null, null);
        });
    }

    @Test
    @DisplayName("改 sugar：只重算引用 sugar 的规则，其他规则的结论行不动")
    void onlyDependentRuleIsRecomputed() {
        when(resultMapper.selectList(any())).thenReturn(List.of(
                result("R-SUGAR", CheckStatus.PASSED), result("R-FAT", CheckStatus.PASSED)));

        Dtos.CorrectionResult result = service.correctField(1L, "sugar", "12", "2025", null);

        assertThat(result.affectedRules()).isEqualTo(1);
        assertThat(result.changes()).hasSize(1);
        assertThat(result.changes().get(0).ruleCode()).isEqualTo("R-SUGAR");
        assertThat(result.changes().get(0).beforeStatus()).isEqualTo("PASSED");
        assertThat(result.changes().get(0).afterStatus()).isEqualTo("MISMATCH");

        verify(resultMapper, times(1)).delete(any());
        ArgumentCaptor<CheckResult> captor = ArgumentCaptor.forClass(CheckResult.class);
        verify(resultMapper, times(1)).insert(captor.capture());
        assertThat(captor.getValue().getRuleCode()).isEqualTo("R-SUGAR");
        assertThat(captor.getValue().getStatus()).isEqualTo("MISMATCH");
        verify(labelService).saveField(any(LabelField.class));
    }

    @Test
    @DisplayName("改 fat：命中另一条规则，sugar 规则不参与")
    void switchesDependentRule() {
        when(labelService.updateField(eq(1L), eq("fat"), eq("30"))).thenReturn(field("fat", "30", "g"));
        when(resultMapper.selectList(any())).thenReturn(List.of());

        Dtos.CorrectionResult result = service.correctField(1L, "fat", "30", "2025", null);

        assertThat(result.affectedRules()).isEqualTo(1);
        ArgumentCaptor<CheckResult> captor = ArgumentCaptor.forClass(CheckResult.class);
        verify(resultMapper).insert(captor.capture());
        assertThat(captor.getValue().getRuleCode()).isEqualTo("R-FAT");
    }

    @Test
    @DisplayName("条件树字段解析：嵌套 children 里的 field 也要算依赖")
    void extractsNestedFields() {
        assertThat(service.fieldsOf("""
                {"type":"GROUP","op":"AND","children":[
                  {"type":"CONDITION","op":"EXISTS","field":"sugar"},
                  {"type":"GROUP","op":"NOT","children":[
                    {"type":"CONDITION","op":"REGEX","field":"ingredient_text","value":"零添加"}]}]}
                """)).containsExactly("sugar", "ingredient_text");
    }

    private Label label() {
        Label l = new Label();
        l.setId(1L);
        l.setLabelNo("L-001");
        l.setCategory("糕点");
        return l;
    }

    private LabelField field(String key, String value, String unit) {
        LabelField f = new LabelField();
        f.setId(1L);
        f.setLabelId(1L);
        f.setFieldKey(key);
        f.setFieldLabel(key);
        f.setFieldValue(value);
        f.setUnit(unit);
        f.setNumericValue(new BigDecimal(value));
        f.setConfidence(BigDecimal.ONE);
        f.setManualCorrected(0);
        return f;
    }

    private RuleEntity rule(String code, String name, String field) {
        RuleEntity r = new RuleEntity();
        r.setRuleCode(code);
        r.setRuleName(name);
        r.setStandardVersion("2025");
        r.setClauseNo("4.1");
        r.setSeverity("ERROR");
        r.setVersion(1);
        r.setConditionJson("{\"type\":\"CONDITION\",\"op\":\"EXISTS\",\"field\":\"" + field + "\"}");
        return r;
    }

    private CheckResult result(String code, CheckStatus status) {
        CheckResult r = new CheckResult();
        r.setRuleCode(code);
        r.setStatus(status.name());
        return r;
    }
}
