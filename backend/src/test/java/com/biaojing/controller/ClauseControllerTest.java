package com.biaojing.controller;

import com.biaojing.common.BizException;
import com.biaojing.common.GlobalExceptionHandler;
import com.biaojing.domain.dto.Dtos;
import com.biaojing.service.ClauseService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import java.util.List;

import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * 接口壳的契约测试：统一响应 {code,message,data} 与业务异常映射。
 * 用 standalone MockMvc 而不是 @WebMvcTest——后者会把 @MapperScan 拖进来，
 * 为了一个响应包裹去起数据源不值得，这里只关心 MVC 层。
 */
class ClauseControllerTest {

    private ClauseService clauseService;
    private MockMvc mvc;

    @BeforeEach
    void setUp() {
        clauseService = mock(ClauseService.class);
        mvc = MockMvcBuilders.standaloneSetup(new ClauseController(clauseService))
                .setControllerAdvice(new GlobalExceptionHandler())
                .build();
    }

    @Test
    @DisplayName("GET /api/clauses：统一包裹 code=0，data 是数组")
    void listWrappedInResult() throws Exception {
        when(clauseService.list("2025")).thenReturn(List.of(
                new Dtos.ClauseView(1L, "GB 7718-2025", "2025", "4.4",
                        "要点摘录：禁止零添加", "禁止性用语", null)));

        mvc.perform(get("/api/clauses").param("version", "2025"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(0))
                .andExpect(jsonPath("$.data[0].clauseNo").value("4.4"))
                .andExpect(jsonPath("$.data[0].clauseText").value("要点摘录：禁止零添加"));
    }

    @Test
    @DisplayName("查不到条款：业务异常转成 code=404，message 原样透出")
    void missingClauseMapsToBizCode() throws Exception {
        when(clauseService.get(eq("GB7718"), eq("2025"), eq("9.9")))
                .thenThrow(new BizException(404, "条款不存在: GB7718 2025 9.9"));

        mvc.perform(get("/api/clauses/GB7718/2025/9.9"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(404))
                .andExpect(jsonPath("$.message").value("条款不存在: GB7718 2025 9.9"));
    }
}
