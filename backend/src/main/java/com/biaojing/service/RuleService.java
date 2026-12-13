package com.biaojing.service;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.biaojing.common.BizException;
import com.biaojing.domain.dto.Dtos;
import com.biaojing.domain.entity.RuleEntity;
import com.biaojing.domain.entity.RuleVersionBinding;
import com.biaojing.mapper.RuleMapper;
import com.biaojing.mapper.RuleVersionBindingMapper;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

@Slf4j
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
            map.put("measurementBasis", rule.getMeasurementBasis());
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

    /**
     * 新增规则：v1 + 一条启用绑定。
     * 规则编号必须全库唯一，避免和既有版本混在一起。
     */
    @Transactional
    public RuleEntity create(Dtos.RuleDraftRequest req) {
        String code = required(req.ruleCode(), "规则编号").toUpperCase();
        if (!code.matches("[A-Z0-9-]{3,40}")) {
            throw new BizException("规则编号只能包含大写字母、数字和短横线，长度 3-40");
        }
        if (!ruleMapper.selectAllVersions(code).isEmpty()) {
            throw new BizException(409, "规则编号已存在: " + code);
        }
        RuleEntity rule = new RuleEntity();
        rule.setRuleCode(code);
        rule.setVersion(1);
        applyDraft(rule, req);
        rule.setEnabled(req.enabled() == null || req.enabled() ? 1 : 0);
        ruleMapper.insert(rule);
        bind(rule, rule.getStandardVersion());
        log.info("新增规则: {} v1 绑定 {}", code, rule.getStandardVersion());
        return rule;
    }

    /**
     * 修改规则：不覆盖旧行，而是生成新版本并切换绑定。
     * 这样历史报告、沙箱 diff 和版本历史都还能对上号。
     */
    @Transactional
    public RuleEntity update(String ruleCode, String standardVersion, Dtos.RuleDraftRequest req) {
        String code = required(ruleCode, "规则编号").toUpperCase();
        List<RuleEntity> history = ruleMapper.selectAllVersions(code);
        if (history.isEmpty()) {
            throw new BizException(404, "规则不存在: " + code);
        }
        String version = required(standardVersion, "标准版本");
        RuleEntity source = history.stream()
                .filter(r -> version.equals(r.getStandardVersion()))
                .findFirst()
                .orElse(history.get(0));

        int maxVersion = history.stream()
                .mapToInt(r -> r.getVersion() == null ? 0 : r.getVersion())
                .max().orElse(0);

        RuleEntity next = new RuleEntity();
        next.setRuleCode(code);
        next.setVersion(maxVersion + 1);
        next.setEnabled(req.enabled() == null || req.enabled() ? 1 : 0);
        applyDraft(next, req);
        ruleMapper.insert(next);

        // 同一个规则在同一标准版本下只保留一条启用绑定；
        // 如果改绑到另一版，也把旧版的绑定停掉，避免一条规则在两版重复生效。
        disableBindings(code, version);
        if (!version.equals(next.getStandardVersion())) {
            disableBindings(code, next.getStandardVersion());
        }
        bind(next, next.getStandardVersion());
        log.info("修改规则: {} 生成 v{}，绑定 {}（源 {}）", code, next.getVersion(),
                next.getStandardVersion(), source.getVersion());
        return next;
    }

    private void applyDraft(RuleEntity rule, Dtos.RuleDraftRequest req) {
        String name = required(req.ruleName(), "规则名称");
        String condition = required(req.conditionJson(), "条件树");
        JsonNode tree;
        try {
            tree = objectMapper.readTree(condition);
        } catch (Exception e) {
            throw new BizException("条件树不是合法 JSON：" + e.getMessage());
        }
        if (tree == null || !tree.isObject() || tree.path("type").asText("").isBlank()) {
            throw new BizException("条件树缺少 type（GROUP / CONDITION / STRATEGY）");
        }
        Set<String> types = Set.of("GROUP", "CONDITION", "STRATEGY");
        if (!types.contains(tree.path("type").asText())) {
            throw new BizException("条件树 type 只能是 GROUP / CONDITION / STRATEGY");
        }

        rule.setRuleName(name);
        rule.setStandardCode(required(req.standardCode(), "标准号"));
        String version = required(req.standardVersion(), "标准版本");
        if (!Set.of("2011", "2025").contains(version)) {
            throw new BizException("标准版本只能是 2011 或 2025");
        }
        rule.setStandardVersion(version);
        rule.setClauseNo(req.clauseNo());
        rule.setCategoryScope(req.categoryScope());
        rule.setCheckType(blank(req.checkType()) ? "COMBINE" : req.checkType());
        rule.setMeasurementBasis(blank(req.measurementBasis()) ? "NONE" : req.measurementBasis());
        rule.setSeverity(blank(req.severity()) ? "WARN" : req.severity());
        rule.setActionLevel(blank(req.actionLevel()) ? "SHOULD_FIX" : req.actionLevel());
        rule.setExpectedDesc(req.expectedDesc());
        rule.setHumanText(req.humanText());
        rule.setEvidenceRef(req.evidenceRef());
        try {
            rule.setConditionJson(objectMapper.writeValueAsString(tree));
        } catch (Exception e) {
            throw new BizException("条件树序列化失败");
        }
    }

    private void disableBindings(String ruleCode, String version) {
        for (RuleVersionBinding old : bindingMapper.selectByRuleCodeAndVersion(ruleCode, version)) {
            if (!"DISABLED".equals(old.getStatus())) {
                old.setStatus("DISABLED");
                bindingMapper.updateById(old);
            }
        }
    }

    private void bind(RuleEntity rule, String version) {
        RuleVersionBinding binding = new RuleVersionBinding();
        binding.setRuleId(rule.getId());
        binding.setStandardVersion(version);
        binding.setStatus("ENABLED");
        bindingMapper.insert(binding);
    }

    private String required(String value, String label) {
        if (blank(value)) {
            throw new BizException(label + "不能为空");
        }
        return value.trim();
    }

    private boolean blank(String value) {
        return value == null || value.isBlank();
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
