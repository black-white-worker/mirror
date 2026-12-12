package com.biaojing.service;

import com.biaojing.common.BizException;
import com.biaojing.domain.entity.RuleEntity;
import com.biaojing.domain.entity.RuleVersionBinding;
import com.biaojing.mapper.RuleMapper;
import com.biaojing.mapper.RuleVersionBindingMapper;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 规则库查询的回归测试。
 * 规则实验室按"绑定版本"取数，不能拿 rule.standard_version 文本过滤——
 * 那个字段是逗号拼接的说明文字，曾导致共享规则在两版都查不到。
 */
class RuleServiceTest {

    private RuleMapper ruleMapper;
    private RuleVersionBindingMapper bindingMapper;
    private RuleService service;

    @BeforeEach
    void setUp() {
        ruleMapper = mock(RuleMapper.class);
        bindingMapper = mock(RuleVersionBindingMapper.class);
        service = new RuleService(ruleMapper, bindingMapper, new ObjectMapper());
    }

    @Test
    @DisplayName("listView(2025)：走绑定表取数，条件树反序列化成对象，绑定状态拼成 版本:状态")
    void listViewByBindingVersion() {
        RuleEntity rule = rule(1L, "BJ-ALG-001", "禁用零添加");
        when(ruleMapper.selectByBindingVersion("2025")).thenReturn(List.of(rule));
        RuleVersionBinding binding = new RuleVersionBinding();
        binding.setRuleId(1L);
        binding.setStandardVersion("2025");
        binding.setStatus("ENABLED");
        when(bindingMapper.selectList(any())).thenReturn(List.of(binding));

        List<Map<String, Object>> views = service.listView("2025");

        assertThat(views).hasSize(1);
        Map<String, Object> view = views.get(0);
        assertThat(view.get("ruleCode")).isEqualTo("BJ-ALG-001");
        assertThat(view.get("condition")).isInstanceOf(JsonNode.class);
        assertThat(((JsonNode) view.get("condition")).get("op").asText()).isEqualTo("NOT");
        assertThat(view.get("bindings")).isEqualTo(List.of("2025:ENABLED"));
        verify(ruleMapper).selectByBindingVersion("2025");
    }

    @Test
    @DisplayName("listView(空)：不过滤版本，按规则编号升序、版本倒序取全部")
    void listViewAllVersions() {
        when(ruleMapper.selectList(any())).thenReturn(List.of(rule(1L, "BJ-A", "A")));
        when(bindingMapper.selectList(any())).thenReturn(List.of());

        List<Map<String, Object>> views = service.listView(" ");

        assertThat(views).hasSize(1);
        verify(ruleMapper).selectList(any());
    }

    @Test
    @DisplayName("条件树坏掉时原样返回字符串，规则实验室仍能把坏 JSON 展示出来")
    void listViewKeepsBrokenCondition() {
        RuleEntity rule = rule(1L, "BJ-BAD", "坏规则");
        rule.setConditionJson("{oops");
        when(ruleMapper.selectByBindingVersion("2025")).thenReturn(List.of(rule));
        when(bindingMapper.selectList(any())).thenReturn(List.of());

        Object condition = service.listView("2025").get(0).get("condition");

        assertThat(condition).isEqualTo("{oops");
    }

    @Test
    @DisplayName("allVersions：查不到规则抛 404")
    void allVersionsUnknown() {
        when(ruleMapper.selectAllVersions("BJ-X")).thenReturn(List.of());
        assertThatThrownBy(() -> service.allVersions("BJ-X"))
                .isInstanceOf(BizException.class).hasMessageContaining("规则不存在");
    }

    @Test
    @DisplayName("toggle：改启用位并落库；规则不存在抛 404")
    void toggleEnabled() {
        RuleEntity rule = rule(2L, "BJ-C", "C");
        when(ruleMapper.selectById(2L)).thenReturn(rule);

        service.toggle(2L, false);

        assertThat(rule.getEnabled()).isZero();
        verify(ruleMapper).updateById(rule);

        when(ruleMapper.selectById(3L)).thenReturn(null);
        assertThatThrownBy(() -> service.toggle(3L, true))
                .isInstanceOf(BizException.class).hasMessageContaining("规则不存在");
    }

    private static RuleEntity rule(Long id, String code, String name) {
        RuleEntity r = new RuleEntity();
        r.setId(id);
        r.setRuleCode(code);
        r.setRuleName(name);
        r.setStandardCode("GB 7718-2025");
        r.setStandardVersion("2025");
        r.setClauseNo("4.4");
        r.setEnabled(1);
        r.setVersion(1);
        r.setConditionJson("{\"type\":\"GROUP\",\"op\":\"NOT\",\"children\":[]}");
        return r;
    }
}
