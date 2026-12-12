package com.biaojing.controller;

import com.biaojing.common.Result;
import com.biaojing.domain.dto.Dtos;
import com.biaojing.domain.entity.RuleEntity;
import com.biaojing.service.MigrationService;
import com.biaojing.service.SandboxService;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api")
@RequiredArgsConstructor
public class SandboxController {

    private final SandboxService sandboxService;
    private final MigrationService migrationService;
    private final com.biaojing.service.ExportService exportService;

    @PostMapping("/sandbox/run")
    public Result<Dtos.SandboxRunResult> run(@RequestBody Dtos.SandboxRunRequest req) {
        return Result.ok(sandboxService.run(req));
    }

    @PostMapping("/sandbox/{runId}/publish")
    public Result<RuleEntity> publish(@PathVariable Long runId) {
        return Result.ok(sandboxService.publish(runId));
    }

    @PostMapping("/sandbox/rollback")
    public Result<Map<String, Object>> rollback(@RequestParam String ruleCode,
                                                @RequestParam Integer version) {
        int affected = sandboxService.rollback(ruleCode, version);
        return Result.ok(Map.of("ruleCode", ruleCode, "version", version, "affected", affected));
    }

    /** 换版 diff：同一标签跑两版规则，按 rule_code 对齐（只算不存） */
    @GetMapping("/migration/diff")
    public Result<Dtos.MigrationResult> diff(@RequestParam Long labelId,
                                             @RequestParam(defaultValue = "2011") String from,
                                             @RequestParam(defaultValue = "2025") String to) {
        return Result.ok(migrationService.diff(labelId, from, to));
    }

    /** 生成整改清单：落库，可勾"已改"、可导出 */
    @PostMapping("/migration/plan")
    public Result<Dtos.MigrationResult> plan(@RequestParam Long labelId,
                                             @RequestParam(defaultValue = "2011") String from,
                                             @RequestParam(defaultValue = "2025") String to) {
        return Result.ok(migrationService.plan(labelId, from, to));
    }

    @GetMapping("/migration/items")
    public Result<List<Dtos.MigrationItemView>> items(@RequestParam Long labelId,
                                                      @RequestParam(defaultValue = "2011") String from,
                                                      @RequestParam(defaultValue = "2025") String to) {
        return Result.ok(migrationService.items(labelId, from, to));
    }

    @PostMapping("/migration/items/{id}/done")
    public Result<Void> done(@PathVariable Long id, @RequestParam(defaultValue = "true") boolean done) {
        migrationService.markDone(id, done);
        return Result.ok();
    }

    @GetMapping("/migration/export.xlsx")
    public org.springframework.http.ResponseEntity<byte[]> exportPlan(
            @RequestParam Long labelId,
            @RequestParam(defaultValue = "2011") String from,
            @RequestParam(defaultValue = "2025") String to) {
        byte[] body = exportService.migration(labelId, from, to);
        return org.springframework.http.ResponseEntity.ok()
                .header("Content-Disposition",
                        "attachment; filename=\"biaojing-migration-" + labelId + "-" + from + "-" + to + ".xlsx\"")
                .contentType(org.springframework.http.MediaType.parseMediaType(
                        "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet"))
                .body(body);
    }
}
