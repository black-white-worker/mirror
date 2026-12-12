package com.biaojing.controller;

import com.biaojing.common.Result;
import com.biaojing.domain.dto.Dtos;
import com.biaojing.service.LedgerService;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.time.LocalDate;
import java.util.List;

@RestController
@RequestMapping("/api/ledger")
@RequiredArgsConstructor
public class LedgerController {

    private final LedgerService ledgerService;

    @GetMapping
    public Result<List<Dtos.LedgerRow>> list() {
        return Result.ok(ledgerService.list());
    }

    /** “我这批二月生产的货，三月十六号之后还能不能卖” */
    @PostMapping("/transition")
    public Result<Dtos.TransitionResult> transition(@RequestBody Dtos.TransitionRequest req) {
        LocalDate date = req.productionDate() == null || req.productionDate().isBlank()
                ? null : LocalDate.parse(req.productionDate());
        return Result.ok(ledgerService.transition(date, req.shelfLifeDays(), req.forbiddenWording()));
    }
}
