package com.biaojing.service;

import com.biaojing.common.BizException;
import com.biaojing.domain.dto.Dtos;
import com.biaojing.domain.entity.Label;
import com.biaojing.domain.entity.MigrationItem;
import com.biaojing.domain.entity.RuleEntity;
import com.biaojing.enums.CheckStatus;
import com.biaojing.mapper.LabelMapper;
import com.biaojing.mapper.MigrationItemMapper;
import com.biaojing.mapper.RuleMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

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
 * 换版 diff 与整改清单的回归测试。
 * 重点不是"算得出差异"，而是：差异按规则对齐、清单落库后能保留已勾完成的状态、
 * 重新生成不能把用户勾过的进度清掉。
 */
class MigrationServiceTest {

    private LabelMapper labelMapper;
    private RuleMapper ruleMapper;
    private MigrationItemMapper itemMapper;
    private CheckService checkService;
    private MigrationService service;

    private final Label label = label();

    @BeforeEach
    void setUp() {
        labelMapper = mock(LabelMapper.class);
        ruleMapper = mock(RuleMapper.class);
        itemMapper = mock(MigrationItemMapper.class);
        checkService = mock(CheckService.class);
        service = new MigrationService(labelMapper, ruleMapper, itemMapper, checkService);

        when(labelMapper.selectById(1L)).thenReturn(label);
        when(checkService.firstField(anyString())).thenReturn("ingredient_text");

        when(ruleMapper.selectEnabledByVersion("2011", "糕点")).thenReturn(List.of(
                rule("A", "旧配料规则", "4.1.3"),
                rule("B", "旧日期规则", "4.1.7")));
        when(ruleMapper.selectEnabledByVersion("2025", "糕点")).thenReturn(List.of(
                rule("A", "新配料规则", "4.2"),
                rule("C", "新日期规则", "4.3.1")));

        Map<String, CheckStatus> from = new LinkedHashMap<>();
        from.put("A", CheckStatus.MISMATCH);
        from.put("B", CheckStatus.PASSED);
        Map<String, CheckStatus> to = new LinkedHashMap<>();
        to.put("A", CheckStatus.PASSED);
        to.put("C", CheckStatus.MISMATCH);
        when(checkService.evaluateAll(label, "2011")).thenReturn(from);
        when(checkService.evaluateAll(label, "2025")).thenReturn(to);
    }

    @Test
    @DisplayName("diff：按规则编号对齐，新增/废止/结论翻转分别计数，不落库")
    void diffComputesThreeChangeTypes() {
        Dtos.MigrationResult result = service.diff(1L, "2011", "2025");

        assertThat(result.added()).isEqualTo(1);
        assertThat(result.removed()).isEqualTo(1);
        assertThat(result.changed()).isEqualTo(1);
        assertThat(result.persisted()).isZero();
        assertThat(result.items()).extracting(Dtos.MigrationItemView::ruleCode)
                .containsExactly("A", "B", "C");
        assertThat(result.items()).extracting(Dtos.MigrationItemView::changeType)
                .containsExactly("MODIFIED", "REPEALED", "ADDED");

        Dtos.MigrationItemView modified = result.items().stream()
                .filter(i -> "A".equals(i.ruleCode())).findFirst().orElseThrow();
        assertThat(modified.affectedField()).isEqualTo("ingredient_text");
        assertThat(modified.action()).contains("配料表需改正");
        assertThat(modified.clauseOld()).isEqualTo("4.1.3");
        assertThat(modified.clauseNew()).isEqualTo("4.2");
        assertThat(modified.beforeStatus()).isEqualTo("MISMATCH");
        assertThat(modified.afterStatus()).isEqualTo("PASSED");

        verify(itemMapper, never()).insert(any(MigrationItem.class));
        verify(itemMapper, never()).delete(any());
    }

    @Test
    @DisplayName("plan：清单落库，已勾完成的同规则同变化类型保持完成")
    void planPersistsAndKeepsDoneFlag() {
        MigrationItem done = new MigrationItem();
        done.setLabelId(1L);
        done.setFromVersion("2011");
        done.setToVersion("2025");
        done.setNewRuleCode("A");
        done.setChangeType("MODIFIED");
        done.setDoneFlag(1);
        when(itemMapper.selectList(any())).thenReturn(List.of(done));

        Dtos.MigrationResult result = service.plan(1L, "2011", "2025");

        assertThat(result.persisted()).isEqualTo(3);
        verify(itemMapper).delete(any());

        ArgumentCaptor<MigrationItem> captor = ArgumentCaptor.forClass(MigrationItem.class);
        verify(itemMapper, times(3)).insert(captor.capture());
        List<MigrationItem> saved = captor.getAllValues();

        MigrationItem a = saved.stream().filter(i -> "A".equals(i.getNewRuleCode())).findFirst().orElseThrow();
        assertThat(a.getDoneFlag()).isEqualTo(1);
        assertThat(a.getOldRuleCode()).isEqualTo("A");
        assertThat(a.getRequiredAction()).contains("配料表");

        MigrationItem c = saved.stream().filter(i -> "C".equals(i.getNewRuleCode())).findFirst().orElseThrow();
        assertThat(c.getDoneFlag()).isZero();
        assertThat(c.getOldRuleCode()).isNull();

        MigrationItem b = saved.stream().filter(i -> "B".equals(i.getOldRuleCode())).findFirst().orElseThrow();
        assertThat(b.getNewRuleCode()).isNull();
        assertThat(b.getRequiredAction()).contains("已废止");
    }

    @Test
    @DisplayName("items：回读清单时规则名来自两版规则并集，勾选状态原样返回")
    void itemsJoinsRuleNames() {
        MigrationItem item = new MigrationItem();
        item.setId(9L);
        item.setNewRuleCode("C");
        item.setChangeType("ADDED");
        item.setRequiredAction("补执行标准");
        item.setDoneFlag(1);
        when(itemMapper.selectList(any())).thenReturn(List.of(item));

        List<Dtos.MigrationItemView> views = service.items(1L, "2011", "2025");

        assertThat(views).hasSize(1);
        assertThat(views.get(0).ruleName()).isEqualTo("新日期规则");
        assertThat(views.get(0).done()).isTrue();
    }

    @Test
    @DisplayName("markDone：清单项不存在时抛 404，避免前端静默失败")
    void markDoneUnknownThrows() {
        when(itemMapper.selectById(3L)).thenReturn(null);
        assertThatThrownBy(() -> service.markDone(3L, true))
                .isInstanceOf(BizException.class).hasMessageContaining("整改项不存在");
    }

    @Test
    @DisplayName("diff：标签不存在时抛 404")
    void diffUnknownLabelThrows() {
        when(labelMapper.selectById(99L)).thenReturn(null);
        assertThatThrownBy(() -> service.diff(99L, "2011", "2025"))
                .isInstanceOf(BizException.class).hasMessageContaining("标签不存在");
    }

    // ------------------------------------------------------------------ 工具

    private static Label label() {
        Label l = new Label();
        l.setId(1L);
        l.setLabelNo("L-001");
        l.setProductName("酥皮桃酥");
        l.setCategory("糕点");
        return l;
    }

    private static RuleEntity rule(String code, String name, String clause) {
        RuleEntity r = new RuleEntity();
        r.setRuleCode(code);
        r.setRuleName(name);
        r.setClauseNo(clause);
        r.setConditionJson("{\"type\":\"CONDITION\",\"op\":\"EXISTS\",\"field\":\"ingredient_text\"}");
        r.setVersion(1);
        return r;
    }
}
