package com.biaojing.service;

import com.biaojing.domain.entity.Clause;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 条款索引的匹配口径回归：同号条款不能串标准，跨版本取用必须带出处标注。
 */
class ClauseIndexTest {

    private static Clause clause(String code, String version, String no, String text) {
        Clause c = new Clause();
        c.setStandardCode(code);
        c.setStandardVersion(version);
        c.setClauseNo(no);
        c.setClauseText(text);
        return c;
    }

    @Test
    @DisplayName("基础号去掉年份后缀")
    void baseCodeStripsYear() {
        assertThat(ClauseService.baseCode("GB 7718-2025")).isEqualTo("GB 7718");
        assertThat(ClauseService.baseCode("GB 28050-2011")).isEqualTo("GB 28050");
        assertThat(ClauseService.baseCode("GB 7718")).isEqualTo("GB 7718");
        assertThat(ClauseService.baseCode(null)).isEmpty();
    }

    @Test
    @DisplayName("同版本同条款号不串标准：7718 的 4.2 是配料表，28050 的 4.2 是 NRV")
    void sameClauseNoDifferentStandard() {
        ClauseService.ClauseIndex index = new ClauseService.ClauseIndex(List.of(
                clause("GB 7718-2025", "2025", "4.2", "配料表递减排列"),
                clause("GB 28050-2025", "2025", "4.2", "NRV% 折算")));

        assertThat(index.resolve("GB 7718-2025", "2025", "4.2")).isEqualTo("配料表递减排列");
        assertThat(index.resolve("GB 28050-2025", "2025", "4.2")).isEqualTo("NRV% 折算");
        assertThat(index.resolve("GB 7718", "2025", "4.2")).isEqualTo("配料表递减排列");
    }

    @Test
    @DisplayName("跨版本取用要标注出处，库里没有就返回 null 让人去核标准原文")
    void crossVersionIsLabelled() {
        ClauseService.ClauseIndex index = new ClauseService.ClauseIndex(List.of(
                clause("GB 7718-2025", "2025", "4.4", "禁止零添加")));

        String borrowed = index.resolve("GB 7718", "2011", "4.4");
        assertThat(borrowed).contains("摘录自 2025 版").contains("禁止零添加");
        assertThat(index.resolve("GB 7718", "2011", "9.9")).isNull();
    }
}
