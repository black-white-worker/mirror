package com.biaojing.service;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.biaojing.common.BizException;
import com.biaojing.common.JudgeSettings;
import com.biaojing.domain.dto.Dtos;
import com.biaojing.domain.entity.CheckResult;
import com.biaojing.domain.entity.Label;
import com.biaojing.domain.entity.RuleEntity;
import com.biaojing.domain.entity.RuleSandboxRun;
import com.biaojing.domain.entity.RuleVersionBinding;
import com.biaojing.engine.EvalContext;
import com.biaojing.engine.RuleExecutor;
import com.biaojing.engine.UnitConverter;
import com.biaojing.enums.CheckStatus;
import com.biaojing.mapper.CheckResultMapper;
import com.biaojing.mapper.LabelFieldMapper;
import com.biaojing.mapper.LabelMapper;
import com.biaojing.mapper.RuleMapper;
import com.biaojing.mapper.RuleSandboxRunMapper;
import com.biaojing.mapper.RuleVersionBindingMapper;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.List;

/**
 * 规则沙箱。
 * 核心约束：草稿只在内存与 rule_sandbox_run 里跑，绝不写 check_result；
 * 发布时新增一个规则版本，不修改旧版本；回滚只切 enabled，
 * 因此历史报告永远保持原样。
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class SandboxService {

    private static final int DRAFT_VERSION = 999;

    private final RuleMapper ruleMapper;
    private final RuleVersionBindingMapper bindingMapper;
    private final RuleSandboxRunMapper runMapper;
    private final LabelMapper labelMapper;
    private final LabelFieldMapper fieldMapper;
    private final CheckResultMapper resultMapper;
    private final RuleExecutor ruleExecutor;
    private final UnitConverter converter;
    private final ObjectMapper objectMapper;
    private final JudgeSettings judge;

    @Transactional
    public Dtos.SandboxRunResult run(Dtos.SandboxRunRequest req) {
        JsonNode draft;
        try {
            draft = objectMapper.readTree(req.draftJson());
        } catch (Exception e) {
            throw new BizException("草稿 JSON 解析失败: " + e.getMessage());
        }
        String ruleCode = text(draft, "ruleCode");
        if (ruleCode == null || ruleCode.isBlank()) {
            throw new BizException("草稿缺少 ruleCode");
        }
        JsonNode condition = draft.get("condition");
        if (condition == null || condition.isNull()) {
            throw new BizException("草稿缺少 condition 条件树");
        }

        RuleEntity probe = new RuleEntity();
        probe.setRuleCode(ruleCode);
        probe.setRuleName(text(draft, "ruleName"));
        probe.setClauseNo(text(draft, "clauseNo"));
        probe.setSeverity(text(draft, "severity") == null ? "WARN" : text(draft, "severity"));
        probe.setHumanText(text(draft, "humanText"));
        probe.setVersion(DRAFT_VERSION);
        try {
            probe.setConditionJson(objectMapper.writeValueAsString(condition));
        } catch (Exception e) {
            throw new BizException("条件树序列化失败");
        }

        String version = req.standardVersion() == null || req.standardVersion().isBlank()
                ? "2025" : req.standardVersion();

        List<Dtos.SandboxDiffItem> items = new ArrayList<>();
        int added = 0, disappeared = 0, changed = 0, affected = 0;

        for (Label label : labelMapper.selectList(null)) {
            EvalContext ctx = new EvalContext(
                    fieldMapper.selectList(Wrappers.<com.biaojing.domain.entity.LabelField>lambdaQuery()
                            .eq(com.biaojing.domain.entity.LabelField::getLabelId, label.getId())),
                    converter, label.getCategory(), judge.confidenceThreshold());

            CheckStatus after = ruleExecutor.execute(probe, ctx).status();
            String beforeStatus = baselineStatus(ruleCode, version, label, ctx);
            String changeType = classify(beforeStatus, after);
            if (changeType == null) {
                continue;
            }
            affected++;
            switch (changeType) {
                case "ADDED" -> added++;
                case "DISAPPEARED" -> disappeared++;
                default -> changed++;
            }
            items.add(new Dtos.SandboxDiffItem(label.getLabelNo(), label.getSkuCode(), ruleCode,
                    changeType, beforeStatus, after.name(),
                    beforeStatus == null ? "（无生效规则）" : CheckStatus.of(beforeStatus).getLabel(),
                    after.getLabel(), message(after)));
        }

        RuleSandboxRun run = new RuleSandboxRun();
        run.setDraftJson(req.draftJson());
        run.setRuleCode(ruleCode);
        run.setStandardVersion(version);
        run.setStatus("DRAFT");
        try {
            run.setDiffJson(objectMapper.writeValueAsString(items));
        } catch (Exception e) {
            run.setDiffJson("[]");
        }
        runMapper.insert(run);

        return new Dtos.SandboxRunResult(run.getId(), ruleCode, affected, added, disappeared, changed, items);
    }

    /** 发布：新增规则版本 + 绑定，旧版本与历史结果均不动 */
    @Transactional
    public RuleEntity publish(Long runId) {
        RuleSandboxRun run = runMapper.selectById(runId);
        if (run == null) {
            throw new BizException(404, "沙箱记录不存在: " + runId);
        }
        if ("PUBLISHED".equals(run.getStatus())) {
            throw new BizException("该草稿已发布，不能重复发布");
        }
        JsonNode draft;
        try {
            draft = objectMapper.readTree(run.getDraftJson());
        } catch (Exception e) {
            throw new BizException("草稿 JSON 解析失败");
        }

        List<RuleEntity> history = ruleMapper.selectAllVersions(run.getRuleCode());
        int maxVersion = history.stream()
                .mapToInt(r -> r.getVersion() == null ? 0 : r.getVersion())
                .max().orElse(0);

        RuleEntity rule = new RuleEntity();
        rule.setRuleCode(run.getRuleCode());
        rule.setRuleName(text(draft, "ruleName"));
        rule.setStandardCode(text(draft, "standardCode"));
        rule.setStandardVersion(run.getStandardVersion());
        rule.setClauseNo(text(draft, "clauseNo"));
        rule.setCategoryScope(text(draft, "categoryScope"));
        rule.setCheckType(text(draft, "checkType") == null ? "COMBINE" : text(draft, "checkType"));
        rule.setMeasurementBasis(text(draft, "measurementBasis") == null ? "NONE" : text(draft, "measurementBasis"));
        rule.setSeverity(text(draft, "severity") == null ? "WARN" : text(draft, "severity"));
        rule.setActionLevel(text(draft, "actionLevel") == null ? "SHOULD_FIX" : text(draft, "actionLevel"));
        rule.setExpectedDesc(text(draft, "expectedDesc"));
        rule.setHumanText(text(draft, "humanText"));
        rule.setEvidenceRef(text(draft, "evidenceRef"));
        rule.setEnabled(1);
        rule.setVersion(maxVersion + 1);
        try {
            rule.setConditionJson(objectMapper.writeValueAsString(draft.get("condition")));
        } catch (Exception e) {
            throw new BizException("条件树序列化失败");
        }
        ruleMapper.insert(rule);

        // 同一标准版本只允许一条生效绑定：先把旧版本在这个版本下的绑定停掉。
        // 只动绑定，不删版本、不动历史 check_result，旧报告仍可复现。
        for (RuleVersionBinding old : bindingMapper.selectByRuleCodeAndVersion(run.getRuleCode(), run.getStandardVersion())) {
            if (!"DISABLED".equals(old.getStatus())) {
                old.setStatus("DISABLED");
                bindingMapper.updateById(old);
            }
        }

        RuleVersionBinding binding = new RuleVersionBinding();
        binding.setRuleId(rule.getId());
        binding.setStandardVersion(run.getStandardVersion());
        binding.setStatus("ENABLED");
        bindingMapper.insert(binding);

        run.setStatus("PUBLISHED");
        runMapper.updateById(run);
        log.info("沙箱发布: rule={} version={}", rule.getRuleCode(), rule.getVersion());
        return rule;
    }

    /**
     * 回滚：只切"哪个版本生效"，不改历史结论。
     * 生效标志放在绑定表上（rule_version_binding.status），因为一条规则可能同时绑多个标准版本，
     * 用 rule.enabled 一刀切会把别的版本一起关掉。
     */
    @Transactional
    public int rollback(String ruleCode, Integer version) {
        List<RuleEntity> list = ruleMapper.selectAllVersions(ruleCode);
        if (list.isEmpty()) {
            throw new BizException(404, "规则不存在: " + ruleCode);
        }
        RuleEntity target = list.stream()
                .filter(r -> r.getVersion() != null && r.getVersion().equals(version))
                .findFirst()
                .orElseThrow(() -> new BizException(404, "规则版本不存在: " + ruleCode + " v" + version));

        int count = 0;
        for (RuleEntity r : list) {
            boolean active = r.getId().equals(target.getId());
            r.setEnabled(active ? 1 : 0);
            ruleMapper.updateById(r);
            for (RuleVersionBinding b : bindingMapper.selectByRuleId(r.getId())) {
                String want = active ? "ENABLED" : "DISABLED";
                if (!want.equals(b.getStatus())) {
                    b.setStatus(want);
                    bindingMapper.updateById(b);
                }
                count++;
            }
        }
        log.info("规则回滚: rule={} 生效版本=v{}, 触碰绑定 {} 条", ruleCode, version, count);
        return count;
    }

    /**
     * 沙箱的"改动前"基线：优先用当前生效版本的规则实时算一遍，
     * 这样没核对过的标签也能给出前后对比；确实没有生效版本时才回落到最近一次核对结果。
     */
    private String baselineStatus(String ruleCode, String version, Label label, EvalContext ctx) {
        RuleEntity active = ruleMapper.selectActiveByCodeAndVersion(ruleCode, version);
        if (active != null) {
            return ruleExecutor.execute(active, ctx).status().name();
        }
        CheckResult before = resultMapper.selectOne(Wrappers.<CheckResult>lambdaQuery()
                .eq(CheckResult::getLabelId, label.getId())
                .eq(CheckResult::getRuleCode, ruleCode)
                .eq(CheckResult::getStandardVersion, version)
                .last("limit 1"));
        return before == null ? null : before.getStatus();
    }

    private String classify(String beforeStatus, CheckStatus after) {
        if (beforeStatus == null) {
            // 全新规则：通过不算影响，其他状态都算“新增影响”，
            // 这样“信息不足”也能被看见，而不是被静默忽略
            return after == CheckStatus.PASSED ? null : "ADDED";
        }
        if (beforeStatus.equals(after.name())) {
            return null;
        }
        if (CheckStatus.PASSED.name().equals(beforeStatus) && after == CheckStatus.MISMATCH) {
            return "ADDED";
        }
        if (!CheckStatus.PASSED.name().equals(beforeStatus) && after == CheckStatus.PASSED) {
            return "DISAPPEARED";
        }
        return "CHANGED";
    }

    private String message(CheckStatus status) {
        return switch (status) {
            case PASSED -> "草稿规则在该标签上通过";
            case MISMATCH -> "草稿规则命中的问题（发布后才会写入正式报告）";
            case NEED_VERIFY -> "字段有值但无法判定，需人工确认";
            default -> "字段缺失，信息不足";
        };
    }

    private String text(JsonNode node, String key) {
        JsonNode v = node.get(key);
        return v == null || v.isNull() ? null : v.asText();
    }
}
