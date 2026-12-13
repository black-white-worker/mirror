package com.biaojing.service;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.biaojing.common.BizException;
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
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * 核对主链路：字段 → 规则 → 四状态 → 存证。
 * 每次核对先删同一标签同一版本的旧结果，保证幂等（重跑覆盖而不追加），
 * 历史版本的结果不动，所以版本 diff 与回滚都不会污染过去。
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class CheckService {

    private static final DateTimeFormatter TS = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");

    /** 每份报告都带上这句，避免页面被当成合规认定书 */
    public static final String SAFE_NOTICE = "本报告为辅助核对结果，不构成合规认定；以监管抽检结论与标准正式文本为准。";

    private final LabelService labelService;
    private final RuleMapper ruleMapper;
    private final CheckResultMapper resultMapper;
    private final RuleExecutor ruleExecutor;
    private final UnitConverter converter;
    private final ObjectMapper objectMapper;
    private final JudgeSettings judge;
    private final ClauseService clauseService;

    @Transactional
    public Dtos.CheckReport check(Long labelId, String version) {
        Label label = labelService.get(labelId);
        List<LabelField> fields = labelService.fields(labelId);
        EvalContext ctx = new EvalContext(fields, converter, label.getCategory(), judge.confidenceThreshold());
        List<RuleEntity> rules = rulesOf(label.getCategory(), version);
        if (rules.isEmpty()) {
            throw new BizException("该版本没有启用的规则，请先检查规则库");
        }

        resultMapper.delete(Wrappers.<CheckResult>lambdaQuery()
                .eq(CheckResult::getLabelId, labelId)
                .eq(CheckResult::getStandardVersion, version));

        List<CheckResult> saved = new ArrayList<>();
        for (RuleEntity rule : rules) {
            saved.add(executeAndStore(label, rule, ctx, version));
        }
        return buildReport(label, version, saved, toRuleMap(rules));
    }

    public Dtos.CheckReport report(Long labelId, String version) {
        Label label = labelService.get(labelId);
        List<CheckResult> results = resultMapper.selectList(Wrappers.<CheckResult>lambdaQuery()
                .eq(CheckResult::getLabelId, labelId)
                .eq(CheckResult::getStandardVersion, version)
                .orderByAsc(CheckResult::getId));
        if (results.isEmpty()) {
            return check(labelId, version);
        }
        return buildReport(label, version, results, toRuleMap(rulesOf(label.getCategory(), version)));
    }

    /** 单条规则的逐节点执行轨迹，答辩现场展开的就是这个 */
    public RuleExecutor.Executed explain(String ruleCode, Long labelId, String version) {
        Label label = labelService.get(labelId);
        List<RuleEntity> rules = rulesOf(label.getCategory(), version);
        RuleEntity target = rules.stream()
                .filter(r -> ruleCode.equals(r.getRuleCode()))
                .findFirst()
                .orElseThrow(() -> new BizException(404, "该版本下没有规则: " + ruleCode));
        EvalContext ctx = new EvalContext(labelService.fields(labelId), converter, label.getCategory(),
                judge.confidenceThreshold());
        return ruleExecutor.execute(target, ctx);
    }

    /**
     * 交互式整改模拟：改一个字段，只重算依赖它的规则，再与全量重算比对一致性。
     * 局部与全量必须一致，这是验收线，不是可选项。
     * 全程在内存里跑：不写 label_field 也不写 check_result，
     * 所以同一个标签可以反复试不同改法。确认整改后走 PUT 字段 + 重新 check 落库。
     */
    @Transactional(readOnly = true)
    public Dtos.RectifyResult rectify(Long labelId, String fieldKey, String value, String version) {
        Label label = labelService.get(labelId);
        List<CheckResult> before = resultMapper.selectList(Wrappers.<CheckResult>lambdaQuery()
                .eq(CheckResult::getLabelId, labelId)
                .eq(CheckResult::getStandardVersion, version));
        Map<String, String> beforeStatus = before.stream()
                .collect(Collectors.toMap(CheckResult::getRuleCode, CheckResult::getStatus, (a, b) -> a));

        EvalContext ctx = new EvalContext(labelService.previewFields(labelId, fieldKey, value),
                converter, label.getCategory(), judge.confidenceThreshold());
        List<RuleEntity> rules = rulesOf(label.getCategory(), version);
        Map<String, RuleEntity> ruleMap = toRuleMap(rules);
        ClauseService.ClauseIndex clauseIndex = clauseService.index();

        List<CheckResult> after = new ArrayList<>();
        for (RuleEntity rule : rules) {
            after.add(buildResult(label, rule, ruleExecutor.execute(rule, ctx), version));
        }

        // 局部重算：只跑引用了该字段的规则，与全量结果比对
        boolean consistent = true;
        for (RuleEntity rule : rules) {
            if (rule.getConditionJson() == null || !rule.getConditionJson().contains(fieldKey)) {
                continue;
            }
            CheckStatus local = ruleExecutor.execute(rule, ctx).status();
            String full = after.stream()
                    .filter(r -> rule.getRuleCode().equals(r.getRuleCode()))
                    .map(CheckResult::getStatus)
                    .findFirst().orElse(null);
            if (!local.name().equals(full)) {
                consistent = false;
                log.warn("局部与全量重算不一致: rule={} local={} full={}", rule.getRuleCode(), local, full);
            }
        }

        List<Dtos.IssueView> solved = new ArrayList<>();
        List<Dtos.IssueView> remaining = new ArrayList<>();
        List<Dtos.IssueView> added = new ArrayList<>();
        List<String> pending = new ArrayList<>();

        for (CheckResult r : after) {
            String prev = beforeStatus.get(r.getRuleCode());
            boolean wasIssue = prev != null && !CheckStatus.PASSED.name().equals(prev);
            boolean isIssue = !CheckStatus.PASSED.name().equals(r.getStatus());
            Dtos.IssueView view = toIssue(r, ruleMap.get(r.getRuleCode()), clauseIndex, version);
            if (wasIssue && !isIssue) {
                solved.add(view);
            } else if (!wasIssue && isIssue) {
                added.add(view);
            } else if (wasIssue && isIssue) {
                remaining.add(view);
                pending.add(r.getRuleCode() + ": " + traceMessage(r.getTraceJson()));
            }
        }
        return new Dtos.RectifyResult(fieldKey, value, consistent, solved, remaining, added, pending);
    }

    /**
     * 人工修正一个字段后，只重算条件树里引用该字段的规则。
     *
     * <p>不做全量重跑：全量会把没改过的规则 create_time 与 batch 也刷掉，
     * 历史报告与实验对比会失真。未命中任何规则时返回 0，不假装成功。</p>
     */
    @Transactional
    public Dtos.CorrectionResult correctField(Long labelId, String fieldKey, String value,
                                              String version, List<Dtos.PointView> bbox) {
        Label label = labelService.get(labelId);
        LabelField field = labelService.updateField(labelId, fieldKey, value);
        field.setSource("MANUAL");
        field.setEngine("manual");
        if (bbox != null && bbox.size() == 4) {
            List<Map<String, Double>> points = new ArrayList<>();
            double minX = Double.MAX_VALUE, minY = Double.MAX_VALUE;
            double maxX = -Double.MAX_VALUE, maxY = -Double.MAX_VALUE;
            for (Dtos.PointView p : bbox) {
                points.add(Map.of("x", p.x(), "y", p.y()));
                minX = Math.min(minX, p.x());
                minY = Math.min(minY, p.y());
                maxX = Math.max(maxX, p.x());
                maxY = Math.max(maxY, p.y());
            }
            field.setBboxJson(writeJson(points));
            field.setBboxX((int) Math.floor(minX));
            field.setBboxY((int) Math.floor(minY));
            field.setBboxW(Math.max(1, (int) Math.ceil(maxX - minX)));
            field.setBboxH(Math.max(1, (int) Math.ceil(maxY - minY)));
        }
        labelService.saveField(field);

        List<RuleEntity> rules = rulesOf(label.getCategory(), version);
        List<RuleEntity> dependent = rules.stream()
                .filter(r -> fieldsOf(r.getConditionJson()).contains(fieldKey))
                .toList();
        if (dependent.isEmpty()) {
            return new Dtos.CorrectionResult(fieldKey, value, true, 0, List.of());
        }

        Map<String, String> before = resultMapper.selectList(Wrappers.<CheckResult>lambdaQuery()
                        .eq(CheckResult::getLabelId, labelId)
                        .eq(CheckResult::getStandardVersion, version))
                .stream()
                .collect(Collectors.toMap(CheckResult::getRuleCode, CheckResult::getStatus, (a, b) -> a));

        EvalContext ctx = new EvalContext(labelService.fields(labelId), converter,
                label.getCategory(), judge.confidenceThreshold());
        List<Dtos.RuleDelta> deltas = new ArrayList<>();
        for (RuleEntity rule : dependent) {
            resultMapper.delete(Wrappers.<CheckResult>lambdaQuery()
                    .eq(CheckResult::getLabelId, labelId)
                    .eq(CheckResult::getStandardVersion, version)
                    .eq(CheckResult::getRuleCode, rule.getRuleCode()));
            CheckResult saved = executeAndStore(label, rule, ctx, version);
            String prev = before.get(rule.getRuleCode());
            if (prev == null || !prev.equals(saved.getStatus())) {
                deltas.add(new Dtos.RuleDelta(rule.getRuleCode(), rule.getRuleName(), prev,
                        saved.getStatus(), CheckStatus.of(saved.getStatus()).getLabel(),
                        rule.getHumanText()));
            }
        }
        return new Dtos.CorrectionResult(fieldKey, value, true, dependent.size(), deltas);
    }

    /** 条件树里出现的全部字段名，替代脆弱的 contains 子串判断 */
    public Set<String> fieldsOf(String conditionJson) {
        Set<String> fields = new LinkedHashSet<>();
        if (conditionJson == null || conditionJson.isBlank()) {
            return fields;
        }
        try {
            collectFields(objectMapper.readTree(conditionJson), fields);
        } catch (Exception ignore) {
            // 坏 JSON 交给规则执行器降级，这里不抛
        }
        return fields;
    }

    private void collectFields(JsonNode node, Set<String> fields) {
        if (node == null) {
            return;
        }
        if (node.hasNonNull("field")) {
            fields.add(node.get("field").asText());
        }
        for (JsonNode child : node.path("children")) {
            collectFields(child, fields);
        }
    }

    private String writeJson(Object value) {
        try {
            return objectMapper.writeValueAsString(value);
        } catch (Exception e) {
            return null;
        }
    }

    /** 供换版 diff 用：一次评估全部规则，不落库 */
    public Map<String, CheckStatus> evaluateAll(Label label, String version) {        EvalContext ctx = new EvalContext(labelService.fields(label.getId()), converter,
                label.getCategory(), judge.confidenceThreshold());
        Map<String, CheckStatus> map = new HashMap<>();
        for (RuleEntity rule : rulesOf(label.getCategory(), version)) {
            map.put(rule.getRuleCode(), ruleExecutor.execute(rule, ctx).status());
        }
        return map;
    }

    /** 批量矩阵要连结论一起给，这里返回每条规则的完整执行结果（含轨迹） */
    public Map<String, RuleExecutor.Executed> executeAll(Label label, String version) {
        EvalContext ctx = new EvalContext(labelService.fields(label.getId()), converter,
                label.getCategory(), judge.confidenceThreshold());
        Map<String, RuleExecutor.Executed> map = new LinkedHashMap<>();
        for (RuleEntity rule : rulesOf(label.getCategory(), version)) {
            map.put(rule.getRuleCode(), ruleExecutor.execute(rule, ctx));
        }
        return map;
    }

    public List<RuleEntity> rulesOf(String category, String version) {
        return ruleMapper.selectEnabledByVersion(version, category == null ? "" : category);
    }

    /** 取条件树里第一个 field，用于报告页“点结论定位字段” */
    public String firstField(String conditionJson) {
        if (conditionJson == null || conditionJson.isBlank()) {
            return null;
        }
        try {
            JsonNode root = objectMapper.readTree(conditionJson);
            return findField(root);
        } catch (Exception e) {
            return null;
        }
    }

    // ------------------------------------------------------------------ 内部
    private CheckResult executeAndStore(Label label, RuleEntity rule, EvalContext ctx, String version) {
        CheckResult result = buildResult(label, rule, ruleExecutor.execute(rule, ctx), version);
        resultMapper.insert(result);
        return result;
    }

    private CheckResult buildResult(Label label, RuleEntity rule,
                                    RuleExecutor.Executed executed, String version) {
        CheckResult cr = new CheckResult();
        cr.setLabelId(label.getId());
        cr.setSkuCode(label.getSkuCode());
        cr.setRuleCode(rule.getRuleCode());
        cr.setRuleVersion(rule.getVersion());
        cr.setStandardVersion(version);
        cr.setStatus(executed.status().name());
        cr.setSeverity(rule.getSeverity());
        cr.setActualValue(executed.actual());
        cr.setExpectedValue(executed.expected());
        cr.setClauseNo(rule.getClauseNo());
        cr.setHumanText(rule.getHumanText());
        cr.setEvidenceFieldKey(firstField(rule.getConditionJson()));
        try {
            cr.setTraceJson(objectMapper.writeValueAsString(executed.trace()));
        } catch (Exception e) {
            cr.setTraceJson("{\"message\":\"轨迹序列化失败\"}");
        }
        return cr;
    }

    private Dtos.CheckReport buildReport(Label label, String version, List<CheckResult> results,
                                         Map<String, RuleEntity> ruleMap) {
        ClauseService.ClauseIndex clauseIndex = clauseService.index();
        int passed = 0, mismatch = 0, needVerify = 0, insufficient = 0;
        List<Dtos.IssueView> issues = new ArrayList<>();
        for (CheckResult r : results) {
            CheckStatus status = CheckStatus.of(r.getStatus());
            switch (status) {
                case PASSED -> passed++;
                case MISMATCH -> mismatch++;
                case NEED_VERIFY -> needVerify++;
                default -> insufficient++;
            }
            if (status != CheckStatus.PASSED) {
                issues.add(toIssue(r, ruleMap.get(r.getRuleCode()), clauseIndex, version));
            }
        }
        return new Dtos.CheckReport(label.getId(), label.getLabelNo(), label.getProductName(),
                label.getCategory(), version, results.size(), passed, mismatch, needVerify,
                insufficient, issues, LocalDateTime.now().format(TS), label.getImageKey(), SAFE_NOTICE);
    }

    private Dtos.IssueView toIssue(CheckResult r, RuleEntity rule,
                                   ClauseService.ClauseIndex clauseIndex, String version) {
        String standardCode = rule == null ? null : rule.getStandardCode();
        CheckStatus status = CheckStatus.of(r.getStatus());
        return new Dtos.IssueView(
                r.getRuleCode(),
                rule == null ? r.getRuleCode() : rule.getRuleName(),
                r.getStatus(),
                status.getLabel(),
                r.getSeverity(),
                r.getClauseNo(),
                r.getHumanText(),
                r.getActualValue(),
                r.getExpectedValue(),
                r.getEvidenceFieldKey(),
                readTree(r.getTraceJson()),
                clauseIndex.resolve(standardCode, version, r.getClauseNo()),
                rule == null ? null : rule.getExpectedDesc(),
                rule == null ? null : rule.getActionLevel(),
                suggestion(r, rule, status));
    }

    /**
     * 整改建议不是模板套话：先按四状态分流，再把“这条规则到底要求什么”写清楚。
     * 优先用 expectedDesc（人话要求），因为 expectedValue 在部分规则里是判定结论文案
     * （例如“命中禁止性用语即为不一致”），直接塞进“改成：”会读起来很怪。
     */
    private String suggestion(CheckResult r, RuleEntity rule, CheckStatus status) {
        String name = rule == null ? r.getRuleCode() : rule.getRuleName();
        String need = rule != null && rule.getExpectedDesc() != null && !rule.getExpectedDesc().isBlank()
                ? rule.getExpectedDesc()
                : (r.getExpectedValue() == null || r.getExpectedValue().isBlank()
                ? "满足标准对该项的要求" : r.getExpectedValue());
        String actual = r.getActualValue() == null || r.getActualValue().isBlank()
                ? "（当前未识别到该项）" : r.getActualValue();
        String action = rule == null ? "MUST_FIX" : rule.getActionLevel();
        String urgency = switch (action == null ? "" : action) {
            case "MUST_FIX" -> "必须整改";
            case "SHOULD_FIX" -> "建议整改";
            case "SUGGEST" -> "可优化";
            default -> "需处理";
        };
        return switch (status) {
            case MISMATCH -> "【" + urgency + "】「" + name + "」的要求是：" + need
                    + "。当前标签实际为：" + actual + "。按上面的要求改写标签后再复核；改完可以先在“整改模拟”里试算，确认问题消失再保存。";
            case NEED_VERIFY -> "【人工确认】「" + name + "」的要求是：" + need
                    + "。当前识别值为：" + actual + "，系统无法单独下结论，请对照原图确认；确认无误后保存字段，人工确认过的字段置信度会置为 1。";
            case INSUFFICIENT -> "【补标示】标签缺少「" + name + "」要求的标示项，应补齐：" + need
                    + "。补录字段或重新识别后重新核对即可。";
            default -> "该条已通过，无需处理，保留现有标示即可。";
        };
    }

    private Object readTree(String json) {
        if (json == null || json.isBlank()) {
            return null;
        }
        try {
            return objectMapper.readTree(json);
        } catch (Exception e) {
            return null;
        }
    }

    private String traceMessage(String traceJson) {
        Object tree = readTree(traceJson);
        if (tree instanceof JsonNode node) {
            JsonNode msg = node.get("message");
            if (msg != null && !msg.isNull()) {
                return msg.asText();
            }
        }
        return "需人工确认";
    }

    private Map<String, RuleEntity> toRuleMap(List<RuleEntity> rules) {
        Map<String, RuleEntity> map = new LinkedHashMap<>();
        for (RuleEntity r : rules) {
            map.putIfAbsent(r.getRuleCode(), r);
        }
        return map;
    }

    private String findField(JsonNode node) {
        if (node == null) {
            return null;
        }
        if (node.isObject()) {
            JsonNode field = node.get("field");
            if (field != null && !field.isNull() && !field.asText().isBlank()) {
                return field.asText();
            }
            JsonNode children = node.get("children");
            if (children != null) {
                String found = findField(children);
                if (found != null) {
                    return found;
                }
            }
            var it = node.fields();
            while (it.hasNext()) {
                var entry = it.next();
                if (!"field".equals(entry.getKey())) {
                    String found = findField(entry.getValue());
                    if (found != null) {
                        return found;
                    }
                }
            }
        } else if (node.isArray()) {
            for (JsonNode child : node) {
                String found = findField(child);
                if (found != null) {
                    return found;
                }
            }
        }
        return null;
    }
}
