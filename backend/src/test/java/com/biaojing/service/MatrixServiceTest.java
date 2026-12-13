package com.biaojing.service;

import com.biaojing.domain.dto.Dtos;
import com.biaojing.domain.entity.Label;
import com.biaojing.domain.entity.RuleEntity;
import com.biaojing.mapper.LabelMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * 批量矩阵的回归测试。
 * 矩阵的价值在于"不同品类的规则取并集、不适用的格子留空"，
 * 以及第三层"标签 vs 包材"能给出一眼可见的状态。
 */
class MatrixServiceTest {

    private LabelMapper labelMapper;
    private CheckService checkService;
    private LedgerService ledgerService;
    private MatrixService service;

    private final Label cake = label(1L, "L-001", "酥皮桃酥", "SKU-CAKE-001", "糕点");
    private final Label drink = label(2L, "L-002", "柠檬红茶", "SKU-DRINK-002", "饮料");

    @BeforeEach
    void setUp() {
        labelMapper = mock(LabelMapper.class);
        checkService = mock(CheckService.class);
        ledgerService = mock(LedgerService.class);
        service = new MatrixService(labelMapper, checkService, ledgerService);

        when(labelMapper.selectList(any())).thenReturn(List.of(cake, drink));

        // 糕点有 R1、R2；饮料有 R2、R3 → 并集三列，糕点缺 R3、饮料缺 R1
        when(checkService.rulesOf("糕点", "2025")).thenReturn(List.of(
                rule("R1", "配料规则", "{\"type\":\"CONDITION\",\"op\":\"EXISTS\",\"field\":\"ingredient_text\"}"),
                rule("R2", "营养规则", "{\"type\":\"STRATEGY\",\"name\":\"NRV\",\"field\":\"sodium_nrv\"}")));
        when(checkService.rulesOf("饮料", "2025")).thenReturn(List.of(
                rule("R2", "营养规则", "{\"type\":\"STRATEGY\",\"name\":\"NRV\",\"field\":\"sodium_nrv\"}"),
                rule("R3", "日期规则", "{\"type\":\"CONDITION\",\"op\":\"EXISTS\",\"field\":\"shelf_life_end\"}")));

        when(checkService.check(1L, "2025")).thenReturn(report(cake, 3, 1, 1, 1, 0,
                issue("R1", "MISMATCH"), issue("R2", "NEED_VERIFY")));
        when(checkService.check(2L, "2025")).thenReturn(report(drink, 2, 2, 0, 0, 0));

        when(ledgerService.packagingStatus("SKU-CAKE-001")).thenReturn("包材待换");
        when(ledgerService.packagingStatus("SKU-DRINK-002")).thenReturn("包材已对齐");
    }

    @Test
    @DisplayName("build：规则取并集，不适用的格子留空，汇总数与行列一致")
    void buildUnionsRulesAndKeepsBlanks() {
        Dtos.MatrixView view = service.build("2025");

        assertThat(view.ruleCodes()).containsExactly("R1", "R2", "R3");
        assertThat(view.ruleNames()).containsExactly("配料规则", "营养规则", "日期规则");
        assertThat(view.rows()).hasSize(2);

        Dtos.MatrixRow cakeRow = view.rows().get(0);
        assertThat(cakeRow.statuses()).containsExactly("MISMATCH", "NEED_VERIFY", "");
        assertThat(cakeRow.packagingStatus()).isEqualTo("包材待换");
        assertThat(cakeRow.internalIssues()).isEqualTo(1);   // R2 是 STRATEGY 且未通过

        Dtos.MatrixRow drinkRow = view.rows().get(1);
        assertThat(drinkRow.statuses()).containsExactly("", "PASSED", "PASSED");
        assertThat(drinkRow.internalIssues()).isZero();
    }

    @Test
    @DisplayName("build：汇总数 = 各标签四项之和，包材待换单独计数")
    void buildSummarizes() {
        Dtos.MatrixView view = service.build("2025");
        Dtos.MatrixSummary s = view.summary();

        assertThat(s.labels()).isEqualTo(2);
        assertThat(s.passed()).isEqualTo(3);
        assertThat(s.mismatch()).isEqualTo(1);
        assertThat(s.needVerify()).isEqualTo(1);
        assertThat(s.insufficient()).isZero();
        assertThat(s.issues()).isEqualTo(2);
        assertThat(s.internalIssues()).isEqualTo(1);
        assertThat(s.packagingPending()).isEqualTo(1);
        assertThat(view.generatedAt()).isNotBlank();
    }

    // ------------------------------------------------------------------ 工具

    private static Label label(Long id, String no, String name, String sku, String category) {
        Label l = new Label();
        l.setId(id);
        l.setLabelNo(no);
        l.setProductName(name);
        l.setSkuCode(sku);
        l.setCategory(category);
        return l;
    }

    private static RuleEntity rule(String code, String name, String conditionJson) {
        RuleEntity r = new RuleEntity();
        r.setRuleCode(code);
        r.setRuleName(name);
        r.setConditionJson(conditionJson);
        return r;
    }

    private static Dtos.IssueView issue(String code, String status) {
        return new Dtos.IssueView(code, code, status, "不一致", "ERROR", "4.1",
                "说明", "实际", "期望", "ingredient_text", null, "条款",
                "期望说明", "MUST_FIX", "整改建议");
    }

    private static Dtos.CheckReport report(Label label, int total, int passed, int mismatch,
                                           int needVerify, int insufficient, Dtos.IssueView... issues) {
        return new Dtos.CheckReport(label.getId(), label.getLabelNo(), label.getProductName(),
                label.getCategory(), "2025", total, passed, mismatch, needVerify, insufficient,
                List.of(issues), "2026-12-12 20:00:00", null, CheckService.SAFE_NOTICE);
    }
}
