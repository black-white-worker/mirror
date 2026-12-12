package com.biaojing.service;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.biaojing.common.BizException;
import com.biaojing.domain.entity.RuleEntity;
import com.biaojing.domain.entity.RuleVersionBinding;
import com.biaojing.mapper.RuleMapper;
import com.biaojing.mapper.RuleVersionBindingMapper;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

@Service
@RequiredArgsConstructor
public class RuleService {

    private final RuleMapper ruleMapper;
    private final RuleVersionBindingMapper bindingMapper;
    private final ObjectMapper objectMapper;

    /** 规则列表：把条件树解析成对象返回，前端不再自己拼字符串 */
    public List<Map<String, Object>> listView(String version) {
        List<RuleEntity> rules = version == null || version.isBlank()
                ? ruleMapper.selectList(Wrappers.<RuleEntity>lambdaQuery()
                    .orderByAsc(RuleEntity::getRuleCode).orderByDesc(RuleEntity::getVersion))
                : ruleMapper.selectByBindingVersion(version);

        List<Map<String, Object>> views = new ArrayList<>();
        for (RuleEntity rule : rules) {
            Map<String, Object> map = new LinkedHashMap<>();
            map.put("id", rule.getId());
            map.put("ruleCode", rule.getRuleCode());
            map.put("ruleName", rule.getRuleName());
            map.put("standardCode", rule.getStandardCode());
            map.put("standardVersion", rule.getStandardVersion());
            map.put("clauseNo", rule.getClauseNo());
            map.put("categoryScope", rule.getCategoryScope());
            map.put("checkType", rule.getCheckType());
            map.put("severity", rule.getSeverity());
            map.put("actionLevel", rule.getActionLevel());
            map.put("expectedDesc", rule.getExpectedDesc());
            map.put("humanText", rule.getHumanText());
            map.put("evidenceRef", rule.getEvidenceRef());
            map.put("enabled", rule.getEnabled());
            map.put("version", rule.getVersion());
            map.put("condition", readCondition(rule.getConditionJson()));
            map.put("bindings", bindingsOf(rule.getId()));
            views.add(map);
        }
        return views;
    }

    public List<RuleEntity> allVersions(String ruleCode) {
        List<RuleEntity> list = ruleMapper.selectAllVersions(ruleCode);
        if (list.isEmpty()) {
            throw new BizException(404, "规则不存在: " + ruleCode);
        }
        return list;
    }

    @Transactional
    public void toggle(Long id, boolean enabled) {
        RuleEntity rule = ruleMapper.selectById(id);
        if (rule == null) {
            throw new BizException(404, "规则不存在: " + id);
        }
        rule.setEnabled(enabled ? 1 : 0);
        ruleMapper.updateById(rule);
    }

    public List<String> bindingsOf(Long ruleId) {
        List<String> result = new ArrayList<>();
        for (RuleVersionBinding b : bindingMapper.selectList(Wrappers.<RuleVersionBinding>lambdaQuery()
                .eq(RuleVersionBinding::getRuleId, ruleId))) {
            result.add(b.getStandardVersion() + ":" + b.getStatus());
        }
        return result;
    }

    private Object readCondition(String json) {
        try {
            return objectMapper.readTree(json);
        } catch (Exception e) {
            return json;
        }
    }
}
