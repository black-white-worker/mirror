package com.biaojing.controller;

import com.biaojing.common.Result;
import com.biaojing.domain.dto.Dtos;
import com.biaojing.service.SessionService;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/**
 * 核对会话。一次核对 = 一条会话，历史结论以会话快照为准，不被后续重算覆盖。
 */
@RestController
@RequestMapping("/api/sessions")
@RequiredArgsConstructor
public class SessionController {

    private final SessionService sessionService;

    /** 不传 labelId 是对当前账号全量核对；传了就是单标签核对 */
    @PostMapping
    public Result<Dtos.SessionCreated> create(@RequestParam(defaultValue = "2025") String version,
                                              @RequestParam(required = false) Long labelId,
                                              @RequestParam(required = false) String title) {
        return Result.ok(sessionService.create(version, labelId == null ? "BATCH" : "SINGLE",
                title, labelId));
    }

    @GetMapping
    public Result<List<Dtos.SessionSummary>> list() {
        return Result.ok(sessionService.list());
    }

    @GetMapping("/{id}")
    public Result<Dtos.SessionDetail> detail(@PathVariable Long id) {
        return Result.ok(sessionService.detail(id));
    }
}
