package com.biaojing.service;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.biaojing.domain.dto.Dtos;
import com.biaojing.domain.entity.Label;
import com.biaojing.domain.entity.RuleEntity;
import com.biaojing.enums.CheckStatus;
import com.biaojing.mapper.LabelMapper;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 批量核对矩阵：横轴规则、纵轴标签，单元格是四状态。
 * 这一页存在的意义不是"好看"，而是让"同一批包材到底有几处要改"
 * 能按规则而不是按单个标签去看；同时给出第三层（标签 vs 包材）结论。
 */
@Service
@RequiredArgsConstructor
public class MatrixService {

    private static final DateTimeFormatter TS = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");

    private final LabelMapper labelMapper;
    private final CheckService checkService;
    private final LedgerService ledgerService;

    public Dtos.MatrixView build(String version) {
        List<Label> labels = labelMapper.selectList(Wrappers.<Label>lambdaQuery().orderByAsc(Label::getId));
        return build(version, labels);
    }

    /**
     * 指定标签集合构建矩阵。核对会话要按“当前账号的标签”建快照，
     * 不能再用全库数据，否则会话里会混进别人的标签。
     */
    public Dtos.MatrixView build(String version, List<Label> labels) {
        // 规则按品类不同，矩阵取并集，不适用的格子留空
        Map<Long, List<RuleEntity>> rulesByLabel = new LinkedHashMap<>();
        Set<String> codeSet = new LinkedHashSet<>();
        Map<String, String> names = new HashMap<>();
        for (Label label : labels) {
            List<RuleEntity> rules = checkService.rulesOf(label.getCategory(), version);
            rulesByLabel.put(label.getId(), rules);
            for (RuleEntity r : rules) {
                codeSet.add(r.getRuleCode());
                names.putIfAbsent(r.getRuleCode(), r.getRuleName());
            }
        }
        List<String> codes = new ArrayList<>(codeSet);

        List<Dtos.MatrixRow> rows = new ArrayList<>();
        int totalPassed = 0, totalMismatch = 0, totalNeedVerify = 0, totalInsufficient = 0;
        int totalIssues = 0, totalInternal = 0, packagingPending = 0;

        for (Label label : labels) {
            // 走 check 而不是只算内存态：批量核对的结论要落库，报告页才看得到同一份
            Dtos.CheckReport report = checkService.check(label.getId(), version);

            Map<String, String> statusOf = new HashMap<>();
            for (Dtos.IssueView issue : report.issues()) {
                statusOf.put(issue.ruleCode(), issue.status());
            }

            List<RuleEntity> ownRules = rulesByLabel.getOrDefault(label.getId(), List.of());
            Map<String, RuleEntity> ownMap = new HashMap<>();
            for (RuleEntity r : ownRules) {
                ownMap.put(r.getRuleCode(), r);
            }

            List<String> statuses = new ArrayList<>();
            int internal = 0;
            for (String code : codes) {
                if (!ownMap.containsKey(code)) {
                    statuses.add("");
                    continue;
                }
                String status = statusOf.getOrDefault(code, CheckStatus.PASSED.name());
                statuses.add(status);
                if (!CheckStatus.PASSED.name().equals(status)) {
                    String json = ownMap.get(code).getConditionJson();
                    if (json != null && json.contains("\"STRATEGY\"")) {
                        internal++;
                    }
                }
            }

            String packaging = ledgerService.packagingStatus(label.getSkuCode());
            if ("包材待换".equals(packaging)) {
                packagingPending++;
            }

            rows.add(new Dtos.MatrixRow(label.getId(), label.getLabelNo(), label.getProductName(),
                    label.getSkuCode(), label.getCategory(), statuses,
                    report.passed(), report.mismatch(), report.needVerify(), report.insufficient(),
                    internal, packaging));

            totalPassed += report.passed();
            totalMismatch += report.mismatch();
            totalNeedVerify += report.needVerify();
            totalInsufficient += report.insufficient();
            totalIssues += report.mismatch() + report.needVerify() + report.insufficient();
            totalInternal += internal;
        }

        Dtos.MatrixSummary summary = new Dtos.MatrixSummary(labels.size(), totalIssues, totalPassed,
                totalMismatch, totalNeedVerify, totalInsufficient, totalInternal, packagingPending);
        return new Dtos.MatrixView(version, codes, codes.stream().map(c -> names.getOrDefault(c, c)).toList(),
                rows, summary, LocalDateTime.now().format(TS));
    }
}
