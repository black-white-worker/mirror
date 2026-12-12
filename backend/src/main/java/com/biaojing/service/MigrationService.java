package com.biaojing.service;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.biaojing.common.BizException;
import com.biaojing.domain.dto.Dtos;
import com.biaojing.domain.entity.Label;
import com.biaojing.domain.entity.MigrationItem;
import com.biaojing.domain.entity.RuleEntity;
import com.biaojing.enums.CheckStatus;
import com.biaojing.mapper.LabelMapper;
import com.biaojing.mapper.MigrationItemMapper;
import com.biaojing.mapper.RuleMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeSet;

/**
 * 换版迁移 diff 与整改清单。
 * 算法三步：同一标签跑两版规则 → 按 rule_code 对齐 → 按受影响字段聚合出动作。
 * 差异来自数据结构，不靠文字比较；清单可落库，勾"已改"后重新生成不会丢状态。
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class MigrationService {

    private final LabelMapper labelMapper;
    private final RuleMapper ruleMapper;
    private final MigrationItemMapper itemMapper;
    private final CheckService checkService;

    /** 只算不存：报告页"看差异"用 */
    public Dtos.MigrationResult diff(Long labelId, String fromVersion, String toVersion) {
        return compute(labelId, fromVersion, toVersion, false);
    }

    /** 算完落库：成为可勾选、可导出的整改清单 */
    @Transactional
    public Dtos.MigrationResult plan(Long labelId, String fromVersion, String toVersion) {
        return compute(labelId, fromVersion, toVersion, true);
    }

    public List<Dtos.MigrationItemView> items(Long labelId, String fromVersion, String toVersion) {
        Label label = requireLabel(labelId);
        Map<String, String> names = ruleNames(label.getCategory(), fromVersion, toVersion);
        List<MigrationItem> rows = itemMapper.selectList(Wrappers.<MigrationItem>lambdaQuery()
                .eq(MigrationItem::getLabelId, labelId)
                .eq(MigrationItem::getFromVersion, fromVersion)
                .eq(MigrationItem::getToVersion, toVersion)
                .orderByAsc(MigrationItem::getId));
        List<Dtos.MigrationItemView> views = new ArrayList<>();
        for (MigrationItem m : rows) {
            String code = m.getNewRuleCode() != null ? m.getNewRuleCode() : m.getOldRuleCode();
            views.add(new Dtos.MigrationItemView(m.getId(), code, names.get(code), m.getChangeType(),
                    m.getAffectedField(), m.getRequiredAction(), m.getClauseOld(), m.getClauseNew(),
                    null, null, m.getDoneFlag() != null && m.getDoneFlag() == 1));
        }
        return views;
    }

    @Transactional
    public void markDone(Long itemId, boolean done) {
        MigrationItem item = itemMapper.selectById(itemId);
        if (item == null) {
            throw new BizException(404, "整改项不存在: " + itemId);
        }
        item.setDoneFlag(done ? 1 : 0);
        itemMapper.updateById(item);
    }

    // ------------------------------------------------------------------ 内部
    private Dtos.MigrationResult compute(Long labelId, String fromVersion, String toVersion, boolean persist) {
        Label label = requireLabel(labelId);

        Map<String, CheckStatus> from = checkService.evaluateAll(label, fromVersion);
        Map<String, CheckStatus> to = checkService.evaluateAll(label, toVersion);

        Map<String, RuleEntity> fromRules = ruleMap(label.getCategory(), fromVersion);
        Map<String, RuleEntity> toRules = ruleMap(label.getCategory(), toVersion);

        TreeSet<String> codes = new TreeSet<>();
        codes.addAll(from.keySet());
        codes.addAll(to.keySet());

        List<Dtos.MigrationItemView> views = new ArrayList<>();
        List<MigrationItem> toSave = new ArrayList<>();
        int added = 0, removed = 0, changed = 0;

        for (String code : codes) {
            CheckStatus before = from.get(code);
            CheckStatus after = to.get(code);
            RuleEntity rule = after != null ? toRules.get(code) : fromRules.get(code);
            String field = rule == null ? null : checkService.firstField(rule.getConditionJson());
            String ruleName = rule == null ? code : rule.getRuleName();

            String changeType = null;
            String action = null;
            String clauseOld = fromRules.get(code) == null ? null : fromRules.get(code).getClauseNo();
            String clauseNew = toRules.get(code) == null ? null : toRules.get(code).getClauseNo();

            if (before == null && after != null) {
                changeType = "ADDED";
                action = actionOf(field, "补");
                added++;
            } else if (before != null && after == null) {
                changeType = "REPEALED";
                action = "该条在目标版本已废止，保留原结论作为历史";
                removed++;
            } else if (before != null && after != null && before != after) {
                changeType = "MODIFIED";
                action = actionOf(field, "改");
                changed++;
            }
            if (changeType == null) {
                continue;
            }

            views.add(new Dtos.MigrationItemView(null, code, ruleName, changeType, field, action,
                    clauseOld, clauseNew,
                    before == null ? null : before.name(), after == null ? null : after.name(), false));

            MigrationItem item = new MigrationItem();
            item.setLabelId(labelId);
            item.setFromVersion(fromVersion);
            item.setToVersion(toVersion);
            item.setOldRuleCode(before == null ? null : code);
            item.setNewRuleCode(after == null ? null : code);
            item.setChangeType(changeType);
            item.setAffectedField(field);
            item.setRequiredAction(action);
            item.setClauseOld(clauseOld);
            item.setClauseNew(clauseNew);
            item.setDoneFlag(0);
            toSave.add(item);
        }

        int persisted = 0;
        if (persist) {
            // 重新生成时保留"已勾完成"的状态：同一 ruleCode + 同一动作视为同一条
            Map<String, Integer> doneBefore = new HashMap<>();
            for (MigrationItem old : itemMapper.selectList(Wrappers.<MigrationItem>lambdaQuery()
                    .eq(MigrationItem::getLabelId, labelId)
                    .eq(MigrationItem::getFromVersion, fromVersion)
                    .eq(MigrationItem::getToVersion, toVersion))) {
                String key = (old.getNewRuleCode() != null ? old.getNewRuleCode() : old.getOldRuleCode())
                        + "|" + old.getChangeType();
                doneBefore.put(key, old.getDoneFlag() == null ? 0 : old.getDoneFlag());
            }
            itemMapper.delete(Wrappers.<MigrationItem>lambdaQuery()
                    .eq(MigrationItem::getLabelId, labelId)
                    .eq(MigrationItem::getFromVersion, fromVersion)
                    .eq(MigrationItem::getToVersion, toVersion));
            for (MigrationItem item : toSave) {
                String key = (item.getNewRuleCode() != null ? item.getNewRuleCode() : item.getOldRuleCode())
                        + "|" + item.getChangeType();
                item.setDoneFlag(doneBefore.getOrDefault(key, 0));
                itemMapper.insert(item);
                persisted++;
            }
            log.info("换版清单落库: label={} {}→{} 共 {} 条", label.getLabelNo(), fromVersion, toVersion, persisted);
        }

        return new Dtos.MigrationResult(label.getId(), label.getLabelNo(), fromVersion, toVersion,
                added, removed, changed, views, persisted);
    }

    private Label requireLabel(Long labelId) {
        Label label = labelMapper.selectById(labelId);
        if (label == null) {
            throw new BizException(404, "标签不存在: " + labelId);
        }
        return label;
    }

    private Map<String, RuleEntity> ruleMap(String category, String version) {
        Map<String, RuleEntity> map = new LinkedHashMap<>();
        for (RuleEntity rule : ruleMapper.selectEnabledByVersion(version, category == null ? "" : category)) {
            map.putIfAbsent(rule.getRuleCode(), rule);
        }
        return map;
    }

    private Map<String, String> ruleNames(String category, String fromVersion, String toVersion) {
        Map<String, String> names = new HashMap<>();
        for (RuleEntity r : ruleMap(category, fromVersion).values()) {
            names.put(r.getRuleCode(), r.getRuleName());
        }
        for (RuleEntity r : ruleMap(category, toVersion).values()) {
            names.putIfAbsent(r.getRuleCode(), r.getRuleName());
        }
        return names;
    }

    private String actionOf(String field, String verb) {
        if (field == null) {
            return "核对规则变化，确认标签是否需要" + verb + "正";
        }
        return switch (field) {
            case "ingredient_text" -> "配料表需" + verb + "正（复配展开、禁止性用语）";
            case "sugar", "saturated_fat" -> "营养成分表需" + verb + "标糖与饱和脂肪";
            case "shelf_life_end" -> "日期区域需" + verb + "标保质期到期日";
            case "emphasis_claim" -> "正面用语需" + verb + "正，并补定量标示";
            default -> "字段 " + field + " 需" + verb + "正";
        };
    }
}
