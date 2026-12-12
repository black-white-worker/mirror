package com.biaojing.service;

import com.biaojing.common.BizException;
import com.biaojing.domain.dto.Dtos;
import com.biaojing.domain.entity.Clause;
import com.biaojing.mapper.ClauseMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * 条款查询服务的回归测试：版本过滤、单条查询 404、索引与库数据一致。
 */
class ClauseServiceTest {

    private ClauseMapper clauseMapper;
    private ClauseService service;

    @BeforeEach
    void setUp() {
        clauseMapper = mock(ClauseMapper.class);
        service = new ClauseService(clauseMapper);
    }

    @Test
    @DisplayName("list：按版本过滤后转成视图，字段不丢")
    void listByVersion() {
        when(clauseMapper.selectList(any())).thenReturn(List.of(clause()));

        List<Dtos.ClauseView> views = service.list("2025");

        assertThat(views).hasSize(1);
        assertThat(views.get(0).standardCode()).isEqualTo("GB 7718-2025");
        assertThat(views.get(0).clauseNo()).isEqualTo("4.4");
        assertThat(views.get(0).scope()).isEqualTo("禁止性用语");
    }

    @Test
    @DisplayName("get：按标准号+版本+条款号查，查不到抛 404")
    void getOrThrow() {
        when(clauseMapper.selectOne(any())).thenReturn(clause());
        assertThat(service.get("GB 7718-2025", "2025", "4.4").clauseText()).contains("零添加");

        when(clauseMapper.selectOne(any())).thenReturn(null);
        assertThatThrownBy(() -> service.get("GB 7718-2025", "2025", "9.9"))
                .isInstanceOf(BizException.class).hasMessageContaining("条款不存在");
    }

    @Test
    @DisplayName("index：直接复用库里的条款，能解析到同标准同版本")
    void indexResolvesFromDbRows() {
        when(clauseMapper.selectList(any())).thenReturn(List.of(clause()));

        ClauseService.ClauseIndex index = service.index();

        assertThat(index.resolve("GB 7718-2025", "2025", "4.4")).contains("零添加");
        assertThat(index.resolve("GB 7718", "2025", "4.4")).contains("零添加");
        assertThat(index.resolve("GB 28050-2025", "2025", "4.4")).isNull();
    }

    private static Clause clause() {
        Clause c = new Clause();
        c.setId(1L);
        c.setStandardCode("GB 7718-2025");
        c.setStandardVersion("2025");
        c.setClauseNo("4.4");
        c.setClauseText("要点摘录：禁止使用「零添加」等表述");
        c.setScope("禁止性用语");
        return c;
    }
}
