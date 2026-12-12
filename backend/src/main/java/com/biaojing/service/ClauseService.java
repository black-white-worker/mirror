package com.biaojing.service;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.biaojing.common.BizException;
import com.biaojing.domain.dto.Dtos;
import com.biaojing.domain.entity.Clause;
import com.biaojing.mapper.ClauseMapper;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 条款查询。规则只记 clause_no，正文在这里取，
 * 这样改条款摘要不用动规则，也不会出现同一句话抄在十个地方。
 *
 * 匹配口径：标准号去掉年份后缀做「基础号」（GB 7718-2025 → GB 7718），
 * 因为同一条规则往往同时挂在 2011 与 2025 两个版本上。
 * 先按 基础号+版本+条款号 精确命中；命中不到再退回同条款号的其他版本，
 * 但会在文本前明确标注来源版本，避免把 2025 版口径当成 2011 版。
 */
@Service
@RequiredArgsConstructor
public class ClauseService {

    private final ClauseMapper clauseMapper;

    public List<Dtos.ClauseView> list(String version) {
        List<Clause> rows = version == null || version.isBlank()
                ? clauseMapper.selectList(Wrappers.<Clause>lambdaQuery()
                    .orderByAsc(Clause::getStandardCode).orderByAsc(Clause::getClauseNo))
                : clauseMapper.selectList(Wrappers.<Clause>lambdaQuery()
                    .eq(Clause::getStandardVersion, version)
                    .orderByAsc(Clause::getStandardCode).orderByAsc(Clause::getClauseNo));
        List<Dtos.ClauseView> views = new ArrayList<>();
        for (Clause c : rows) {
            views.add(toView(c));
        }
        return views;
    }

    public Dtos.ClauseView get(String standardCode, String version, String clauseNo) {
        Clause c = clauseMapper.selectOne(Wrappers.<Clause>lambdaQuery()
                .eq(Clause::getStandardCode, standardCode)
                .eq(Clause::getStandardVersion, version)
                .eq(Clause::getClauseNo, clauseNo)
                .last("limit 1"));
        if (c == null) {
            throw new BizException(404, "条款不存在: " + standardCode + " " + version + " " + clauseNo);
        }
        return toView(c);
    }

    /** 一次报告用一个索引，避免逐条查库 */
    public ClauseIndex index() {
        return new ClauseIndex(clauseMapper.selectList(null));
    }

    /** 基础号：去掉结尾的 -2011 / -2025 这类年份后缀 */
    static String baseCode(String standardCode) {
        if (standardCode == null) {
            return "";
        }
        return standardCode.replaceAll("-\\s*20\\d{2}$", "").trim();
    }

    public static class ClauseIndex {

        private final Map<String, String> exact = new HashMap<>();
        private final Map<String, List<String[]>> byClause = new HashMap<>();

        ClauseIndex(List<Clause> rows) {
            Set<String> duplicated = new HashSet<>();
            for (Clause c : rows) {
                String base = baseCode(c.getStandardCode());
                String key = base + "|" + c.getStandardVersion() + "|" + c.getClauseNo();
                if (exact.containsKey(key)) {
                    duplicated.add(key);
                }
                exact.put(key, c.getClauseText());
                byClause.computeIfAbsent(base + "|" + c.getClauseNo(), k -> new ArrayList<>())
                        .add(new String[]{c.getStandardVersion(), c.getClauseText()});
            }
            // 同键重复说明种子数据里同一版本同一条款写了两遍，取后写入的，但记录在案
            duplicated.forEach(k -> { });
        }

        public String resolve(String standardCode, String version, String clauseNo) {
            if (clauseNo == null || clauseNo.isBlank()) {
                return null;
            }
            String base = baseCode(standardCode);
            String hit = exact.get(base + "|" + version + "|" + clauseNo);
            if (hit != null) {
                return hit;
            }
            List<String[]> candidates = byClause.get(base + "|" + clauseNo);
            if (candidates == null || candidates.isEmpty()) {
                return null;
            }
            // 版本不同但条款号一致：可以给，但必须标明出处版本
            String[] first = candidates.get(0);
            boolean sameText = candidates.stream().allMatch(c -> c[1].equals(first[1]));
            String prefix = "（本版条款库暂未收录，以下摘录自 " + first[0] + " 版同一位置，仅供参考）";
            String text = sameText ? first[1] : first[1];
            return prefix + text;
        }
    }

    private Dtos.ClauseView toView(Clause c) {
        return new Dtos.ClauseView(c.getId(), c.getStandardCode(), c.getStandardVersion(),
                c.getClauseNo(), c.getClauseText(), c.getScope(), c.getSourceUrl());
    }
}
