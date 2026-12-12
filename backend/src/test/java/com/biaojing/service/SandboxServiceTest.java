package com.biaojing.service;

import com.biaojing.common.BizException;
import com.biaojing.common.JudgeSettings;
import com.biaojing.domain.dto.Dtos;
import com.biaojing.domain.entity.CheckResult;
import com.biaojing.domain.entity.Label;
import com.biaojing.domain.entity.LabelField;
import com.biaojing.domain.entity.RuleEntity;
import com.biaojing.domain.entity.RuleSandboxRun;
import com.biaojing.domain.entity.RuleVersionBinding;
import com.biaojing.engine.ConditionEvaluator;
import com.biaojing.engine.RuleExecutor;
import com.biaojing.engine.StrategyRegistry;
import com.biaojing.engine.UnitConverter;
import com.biaojing.engine.strategy.EnergyStrategy;
import com.biaojing.engine.strategy.NrvStrategy;
import com.biaojing.mapper.CheckResultMapper;
import com.biaojing.mapper.LabelFieldMapper;
import com.biaojing.mapper.LabelMapper;
import com.biaojing.mapper.RuleMapper;
import com.biaojing.mapper.RuleSandboxRunMapper;
import com.biaojing.mapper.RuleVersionBindingMapper;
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
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 规则沙箱的回归测试。
 * 三条不能破的约束：草稿不写 check_result、发布新增版本不动旧版本、
 * 同标准版本只留一条生效绑定（否则一条规则出两个结论）。
 */
class SandboxServiceTest {

    private RuleMapper ruleMapper;
    private RuleVersionBindingMapper bindingMapper;
    private RuleSandboxRunMapper runMapper;
    private LabelMapper labelMapper;
    private LabelFieldMapper fieldMapper;
    private CheckResultMapper resultMapper;
    private SandboxService service;

    private final ObjectMapper json = new ObjectMapper();

    @BeforeEach
    void setUp() {
        ruleMapper = mock(RuleMapper.class);
        bindingMapper = mock(RuleVersionBindingMapper.class);
        runMapper = mock(RuleSandboxRunMapper.class);
        labelMapper = mock(LabelMapper.class);
        fieldMapper = mock(LabelFieldMapper.class);
        resultMapper = mock(CheckResultMapper.class);

        UnitConverter converter = new UnitConverter();
        RuleExecutor executor = new RuleExecutor(json,
                new ConditionEvaluator(converter, new StrategyRegistry(
                        List.of(new NrvStrategy(), new EnergyStrategy()))));

        service = new SandboxService(ruleMapper, bindingMapper, runMapper, labelMapper, fieldMapper,
                resultMapper, executor, converter, json, new JudgeSettings(0.85, "2027-03-16"));
    }

    @Test
    @DisplayName("run：只对结论翻转的标签出 diff，ADDED 与 DISAPPEARED 分别计数，草稿不落结论表")
    void runClassifiesOnlyFlippedLabels() {
        Label clean = label(1L, "L-001", "酥皮桃酥", "SKU-1");
        Label dirty = label(2L, "L-002", "黄油曲奇", "SKU-2");
        when(labelMapper.selectList(any())).thenReturn(List.of(clean, dirty));
        when(fieldMapper.selectList(any())).thenReturn(
                List.of(field("ingredient_text", "小麦粉、白砂糖", null),
                        field("sugar", "12", "g")),
                List.of(field("ingredient_text", "小麦粉、零添加防腐剂", null),
                        field("sugar", "3", "g")));

        // 线上基线规则：配料里出现「零添加」= 不一致
        when(ruleMapper.selectActiveByCodeAndVersion("R-SUGAR", "2025")).thenReturn(
                rule(1, "R-SUGAR", "{\"type\":\"GROUP\",\"op\":\"NOT\",\"children\":"
                        + "[{\"type\":\"CONDITION\",\"op\":\"REGEX\",\"field\":\"ingredient_text\","
                        + "\"value\":\"(零添加)\"}]}"));
        when(runMapper.insert(any(RuleSandboxRun.class))).thenAnswer(inv -> {
            inv.getArgument(0, RuleSandboxRun.class).setId(77L);
            return 1;
        });

        String draft = """
                {"ruleCode":"R-SUGAR","ruleName":"糖不得超过 10g","clauseNo":"4.2",
                 "severity":"ERROR","humanText":"糖超标",
                 "condition":{"type":"CONDITION","op":"LE","field":"sugar","value":"10","unit":"g"}}
                """;
        Dtos.SandboxRunResult result = service.run(new Dtos.SandboxRunRequest(draft, "2025"));

        assertThat(result.runId()).isEqualTo(77L);
        assertThat(result.affectedLabels()).isEqualTo(2);
        assertThat(result.added()).isEqualTo(1);        // L-001 由通过变不一致
        assertThat(result.disappeared()).isEqualTo(1);  // L-002 由不一致变通过
        assertThat(result.changed()).isZero();
        assertThat(result.items()).extracting(Dtos.SandboxDiffItem::labelNo)
                .containsExactly("L-001", "L-002");

        // 草稿绝不写正式结论表
        verify(resultMapper, never()).insert(any(CheckResult.class));
        verify(resultMapper, never()).delete(any());
    }

    @Test
    @DisplayName("run：草稿缺 ruleCode / condition / 坏 JSON 都要拒绝，并说清缺什么")
    void runRejectsBrokenDraft() {
        assertThatThrownBy(() -> service.run(new Dtos.SandboxRunRequest("{bad json", "2025")))
                .isInstanceOf(BizException.class).hasMessageContaining("解析失败");

        assertThatThrownBy(() -> service.run(new Dtos.SandboxRunRequest(
                "{\"condition\":{\"type\":\"CONDITION\",\"op\":\"EXISTS\",\"field\":\"sugar\"}}", "2025")))
                .isInstanceOf(BizException.class).hasMessageContaining("ruleCode");

        assertThatThrownBy(() -> service.run(new Dtos.SandboxRunRequest(
                "{\"ruleCode\":\"R-X\"}", "2025")))
                .isInstanceOf(BizException.class).hasMessageContaining("condition");
    }

    @Test
    @DisplayName("publish：新增版本号 +1，旧版本绑定置 DISABLED，只加一条新绑定")
    void publishAddsVersionAndDisablesOldBinding() {
        RuleSandboxRun run = new RuleSandboxRun();
        run.setId(5L);
        run.setRuleCode("R-SUGAR");
        run.setStandardVersion("2025");
        run.setStatus("DRAFT");
        run.setDraftJson("""
                {"ruleCode":"R-SUGAR","ruleName":"糖不得超过 10g","clauseNo":"4.2",
                 "severity":"ERROR","humanText":"糖超标",
                 "condition":{"type":"CONDITION","op":"LE","field":"sugar","value":"10","unit":"g"}}
                """);
        when(runMapper.selectById(5L)).thenReturn(run);
        when(ruleMapper.selectAllVersions("R-SUGAR")).thenReturn(List.of(rule(1, "R-SUGAR", "{}")));
        RuleVersionBinding old = binding(101L, 1L, "2025", "ENABLED");
        when(bindingMapper.selectByRuleCodeAndVersion("R-SUGAR", "2025")).thenReturn(List.of(old));
        when(ruleMapper.insert(any(RuleEntity.class))).thenAnswer(inv -> {
            inv.getArgument(0, RuleEntity.class).setId(9L);
            return 1;
        });

        RuleEntity published = service.publish(5L);

        assertThat(published.getVersion()).isEqualTo(2);
        assertThat(published.getStandardVersion()).isEqualTo("2025");
        assertThat(published.getClauseNo()).isEqualTo("4.2");
        assertThat(old.getStatus()).isEqualTo("DISABLED");

        ArgumentCaptor<RuleVersionBinding> captor = ArgumentCaptor.forClass(RuleVersionBinding.class);
        verify(bindingMapper, times(1)).insert(captor.capture());
        assertThat(captor.getValue().getRuleId()).isEqualTo(9L);
        assertThat(captor.getValue().getStatus()).isEqualTo("ENABLED");
        assertThat(run.getStatus()).isEqualTo("PUBLISHED");
    }

    @Test
    @DisplayName("publish：同一草稿不能发布两次")
    void publishTwiceRejected() {
        RuleSandboxRun run = new RuleSandboxRun();
        run.setId(6L);
        run.setStatus("PUBLISHED");
        when(runMapper.selectById(6L)).thenReturn(run);
        assertThatThrownBy(() -> service.publish(6L))
                .isInstanceOf(BizException.class).hasMessageContaining("不能重复发布");
    }

    @Test
    @DisplayName("rollback：只切绑定与启用位，把指定版本恢复生效、其他版本停用")
    void rollbackSwitchesBindings() {
        RuleEntity v1 = rule(1, "R-ALG", "{}");
        v1.setId(1L);
        v1.setEnabled(1);
        RuleEntity v2 = rule(2, "R-ALG", "{}");
        v2.setId(2L);
        v2.setEnabled(0);
        when(ruleMapper.selectAllVersions("R-ALG")).thenReturn(List.of(v2, v1));

        RuleVersionBinding b1 = binding(11L, 1L, "2025", "ENABLED");
        RuleVersionBinding b2 = binding(12L, 2L, "2025", "DISABLED");
        when(bindingMapper.selectByRuleId(1L)).thenReturn(List.of(b1));
        when(bindingMapper.selectByRuleId(2L)).thenReturn(List.of(b2));

        int touched = service.rollback("R-ALG", 2);

        assertThat(touched).isEqualTo(2);
        assertThat(v1.getEnabled()).isZero();
        assertThat(v2.getEnabled()).isEqualTo(1);
        assertThat(b1.getStatus()).isEqualTo("DISABLED");
        assertThat(b2.getStatus()).isEqualTo("ENABLED");
    }

    @Test
    @DisplayName("rollback：规则或版本不存在时抛 404，不能静默成功")
    void rollbackUnknownThrows() {
        when(ruleMapper.selectAllVersions("R-X")).thenReturn(List.of());
        assertThatThrownBy(() -> service.rollback("R-X", 1))
                .isInstanceOf(BizException.class).hasMessageContaining("规则不存在");

        when(ruleMapper.selectAllVersions("R-ALG")).thenReturn(List.of(rule(1, "R-ALG", "{}")));
        assertThatThrownBy(() -> service.rollback("R-ALG", 9))
                .isInstanceOf(BizException.class).hasMessageContaining("规则版本不存在");
    }

    @Test
    @DisplayName("run：没有生效基线时回落到历史结论；都没有则该标签不产生 diff")
    void runWithoutBaselineSkipsUnchanged() {
        when(labelMapper.selectList(any())).thenReturn(List.of(label(1L, "L-001", "桃酥", "SKU-1")));
        when(fieldMapper.selectList(any())).thenReturn(List.of(field("sugar", "12", "g")));
        when(ruleMapper.selectActiveByCodeAndVersion(anyString(), anyString())).thenReturn(null);
        when(resultMapper.selectOne(any())).thenReturn(null);
        when(runMapper.insert(any(RuleSandboxRun.class))).thenAnswer(inv -> {
            inv.getArgument(0, RuleSandboxRun.class).setId(88L);
            return 1;
        });

        Dtos.SandboxRunResult result = service.run(new Dtos.SandboxRunRequest("""
                {"ruleCode":"R-NEW","ruleName":"新规则","clauseNo":"4.1","severity":"WARN","humanText":"提示",
                 "condition":{"type":"CONDITION","op":"EXISTS","field":"sugar"}}
                """, "2025"));

        // 没有基线且草稿通过 = 不算影响
        assertThat(result.affectedLabels()).isZero();
        assertThat(result.items()).isEmpty();
    }

    // ------------------------------------------------------------------ 工具

    private static Label label(Long id, String no, String name, String sku) {
        Label l = new Label();
        l.setId(id);
        l.setLabelNo(no);
        l.setProductName(name);
        l.setSkuCode(sku);
        l.setCategory("糕点");
        return l;
    }

    private static LabelField field(String key, String value, String unit) {
        LabelField f = new LabelField();
        f.setFieldKey(key);
        f.setFieldValue(value);
        f.setUnit(unit);
        f.setConfidence(new BigDecimal("0.97"));
        if (value != null && value.matches("[0-9.]+")) {
            f.setNumericValue(new BigDecimal(value));
        }
        return f;
    }

    private static RuleEntity rule(int version, String code, String conditionJson) {
        RuleEntity r = new RuleEntity();
        r.setId((long) version);
        r.setRuleCode(code);
        r.setRuleName(code);
        r.setStandardCode("GB 7718-2025");
        r.setStandardVersion("2025");
        r.setClauseNo("4.4");
        r.setSeverity("ERROR");
        r.setVersion(version);
        r.setEnabled(1);
        r.setConditionJson(conditionJson);
        return r;
    }

    private static RuleVersionBinding binding(Long id, Long ruleId, String version, String status) {
        RuleVersionBinding b = new RuleVersionBinding();
        b.setId(id);
        b.setRuleId(ruleId);
        b.setStandardVersion(version);
        b.setStatus(status);
        return b;
    }
}
