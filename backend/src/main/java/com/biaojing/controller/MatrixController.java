package com.biaojing.controller;

import com.biaojing.common.Result;
import com.biaojing.domain.dto.Dtos;
import com.biaojing.service.MatrixService;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/matrix")
@RequiredArgsConstructor
public class MatrixController {

    private final MatrixService matrixService;
    private final com.biaojing.service.ExportService exportService;

    /** 批量核对 + 矩阵。POST 与 GET 等价，POST 用于"重新核对"按钮 */
    @GetMapping
    public Result<Dtos.MatrixView> get(@RequestParam(defaultValue = "2025") String version) {
        return Result.ok(matrixService.build(version));
    }

    @PostMapping("/batch-check")
    public Result<Dtos.MatrixView> batchCheck(@RequestParam(defaultValue = "2025") String version) {
        return Result.ok(matrixService.build(version));
    }

    @GetMapping("/export.xlsx")
    public org.springframework.http.ResponseEntity<byte[]> export(
            @RequestParam(defaultValue = "2025") String version) {
        byte[] body = exportService.matrix(version);
        return org.springframework.http.ResponseEntity.ok()
                .header("Content-Disposition", "attachment; filename=\"biaojing-matrix-" + version + ".xlsx\"")
                .contentType(org.springframework.http.MediaType.parseMediaType(
                        "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet"))
                .body(body);
    }
}
