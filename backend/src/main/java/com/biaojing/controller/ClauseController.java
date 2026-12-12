package com.biaojing.controller;

import com.biaojing.common.Result;
import com.biaojing.domain.dto.Dtos;
import com.biaojing.service.ClauseService;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

@RestController
@RequestMapping("/api/clauses")
@RequiredArgsConstructor
public class ClauseController {

    private final ClauseService clauseService;

    @GetMapping
    public Result<List<Dtos.ClauseView>> list(@RequestParam(required = false) String version) {
        return Result.ok(clauseService.list(version));
    }

    @GetMapping("/{standardCode}/{version}/{clauseNo}")
    public Result<Dtos.ClauseView> get(@PathVariable String standardCode,
                                       @PathVariable String version,
                                       @PathVariable String clauseNo) {
        return Result.ok(clauseService.get(standardCode, version, clauseNo));
    }
}
