package com.biaojing.controller;

import com.biaojing.common.Result;
import com.biaojing.domain.dto.Dtos;
import com.biaojing.domain.entity.RuleEntity;
import com.biaojing.engine.RuleExecutor;
import com.biaojing.service.CheckService;
import com.biaojing.service.RuleService;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/rules")
@RequiredArgsConstructor
public class RuleController {

    private final RuleService ruleService;
    private final CheckService checkService;

    @GetMapping
    public Result<List<Map<String, Object>>> list(@RequestParam(required = false) String version) {
        return Result.ok(ruleService.listView(version));
    }

    @GetMapping("/{ruleCode}/versions")
    public Result<List<RuleEntity>> versions(@PathVariable String ruleCode) {
        return Result.ok(ruleService.allVersions(ruleCode));
    }

    /** 新增规则：保存为 v1 并绑定标准版本 */
    @PostMapping
    public Result<RuleEntity> create(@RequestBody Dtos.RuleDraftRequest request) {
        return Result.ok(ruleService.create(request));
    }

    /** 修改规则：生成新版本并切换绑定，历史版本保留 */
    @PutMapping("/{ruleCode}")
    public Result<RuleEntity> update(@PathVariable String ruleCode,
                                     @RequestParam String version,
                                     @RequestBody Dtos.RuleDraftRequest request) {
        return Result.ok(ruleService.update(ruleCode, version, request));
    }

    @PostMapping("/{id}/toggle")
    public Result<Void> toggle(@PathVariable Long id, @RequestParam boolean enabled) {
        ruleService.toggle(id, enabled);
        return Result.ok();
    }

    /** 逐节点执行轨迹：返回完整的 AST 求值树，答辩现场展开的就是它 */
    @GetMapping("/{ruleCode}/explain")
    public Result<RuleExecutor.Executed> explain(@PathVariable String ruleCode,
                                                 @RequestParam Long labelId,
                                                 @RequestParam(defaultValue = "2025") String version) {
        return Result.ok(checkService.explain(ruleCode, labelId, version));
    }
}
