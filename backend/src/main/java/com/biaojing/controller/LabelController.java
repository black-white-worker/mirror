package com.biaojing.controller;

import com.biaojing.common.Result;
import com.biaojing.domain.dto.Dtos;
import com.biaojing.domain.entity.Label;
import com.biaojing.domain.entity.LabelField;
import com.biaojing.enums.CheckStatus;
import com.biaojing.service.CheckService;
import com.biaojing.service.LabelService;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RequestPart;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.List;

@RestController
@RequestMapping("/api/labels")
@RequiredArgsConstructor
public class LabelController {

    private final LabelService labelService;
    private final CheckService checkService;
    private final com.biaojing.service.ExportService exportService;
    private final com.biaojing.recognition.RecognitionService recognitionService;

    /** Excel 版报告：评委和品控更习惯直接打开表格 */
    @GetMapping("/{id}/export.xlsx")
    public ResponseEntity<byte[]> exportXlsx(@PathVariable Long id,
                                             @RequestParam(defaultValue = "2025") String version) {
        byte[] body = exportService.report(id, version);
        String filename = "biaojing-report-" + id + "-" + version + ".xlsx";
        return ResponseEntity.ok()
                .header(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=\"" + filename + "\"")
                .contentType(MediaType.parseMediaType(
                        "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet"))
                .body(body);
    }

    /** 入口一/二：粘贴文字或逐项录入，共用同一套字段 */
    @PostMapping
    public Result<Label> create(@RequestBody Dtos.CheckRequest req) {
        return Result.ok(labelService.createFromText(req));
    }

    /** 入口三：图片上传 + 识别管线（三层落库，前端需显示数据来源） */
    @PostMapping("/image")
    public Result<Label> upload(@RequestPart("file") MultipartFile file,
                               @RequestParam(required = false) String productName,
                               @RequestParam(required = false) String category,
                               @RequestParam(required = false) String skuCode) throws IOException {
        Dtos.RecognitionView view = recognitionService.recognize(file.getBytes(),
                file.getOriginalFilename(), productName, category, skuCode, null);
        if (view.labelId() == null) {
            throw new com.biaojing.common.BizException(422,
                    "图片未通过识别: " + (view.qualityAdvice() == null ? view.degradeReason() : view.qualityAdvice()));
        }
        return Result.ok(labelService.get(view.labelId()));
    }

    @GetMapping
    public Result<List<Label>> list() {
        return Result.ok(labelService.list());
    }

    @GetMapping("/{id}")
    public Result<Label> get(@PathVariable Long id) {
        return Result.ok(labelService.get(id));
    }

    @GetMapping("/{id}/fields")
    public Result<List<Dtos.FieldView>> fields(@PathVariable Long id) {
        return Result.ok(labelService.fieldViews(id));
    }

    @PutMapping("/{id}/fields/{fieldKey}")
    public Result<LabelField> updateField(@PathVariable Long id, @PathVariable String fieldKey,
                                          @RequestBody Dtos.RectifyRequest req) {
        return Result.ok(labelService.updateField(id, fieldKey, req.value()));
    }

    /**
     * 人工修正 + 依赖规则局部重算。
     * 只重跑条件树里引用该字段的规则，返回前后状态变化，供页面提示“影响了哪几条”。
     */
    @PostMapping("/{id}/fields/{fieldKey}/correct")
    public Result<Dtos.CorrectionResult> correct(
            @PathVariable Long id, @PathVariable String fieldKey,
            @RequestBody Dtos.CorrectionRequest req) {
        String version = req.version() == null || req.version().isBlank() ? "2025" : req.version();
        return Result.ok(checkService.correctField(id, fieldKey, req.value(), version, req.bbox()));
    }

    @PostMapping("/{id}/check")
    public Result<Dtos.CheckReport> check(@PathVariable Long id,
                                          @RequestParam(defaultValue = "2025") String version) {
        return Result.ok(checkService.check(id, version));
    }

    @GetMapping("/{id}/report")
    public Result<Dtos.CheckReport> report(@PathVariable Long id,
                                           @RequestParam(defaultValue = "2025") String version) {
        return Result.ok(checkService.report(id, version));
    }

    /** 整改模拟：改一个字段，返回已解决/仍存在/新增/待补，并给一致性结论 */
    @PostMapping("/{id}/rectify")
    public Result<Dtos.RectifyResult> rectify(@PathVariable Long id,
                                              @RequestBody Dtos.RectifyRequest req,
                                              @RequestParam(defaultValue = "2025") String version) {
        return Result.ok(checkService.rectify(id, req.fieldKey(), req.value(), version));
    }

    /** 报告导出：CSV（UTF-8 BOM，Excel 直接打开不乱码）。后续可替换为 FastExcel。 */
    @GetMapping("/{id}/export")
    public ResponseEntity<byte[]> export(@PathVariable Long id,
                                         @RequestParam(defaultValue = "2025") String version) {
        Dtos.CheckReport report = checkService.report(id, version);
        StringBuilder sb = new StringBuilder();
        sb.append("标签编号,产品名称,标准版本,规则编号,状态,条款号,实际问题,期望,人话解释\n");
        for (Dtos.IssueView issue : report.issues()) {
            sb.append(csv(report.labelNo())).append(',')
                    .append(csv(report.productName())).append(',')
                    .append(csv(version)).append(',')
                    .append(csv(issue.ruleCode())).append(',')
                    .append(csv(issue.statusLabel())).append(',')
                    .append(csv(issue.clauseNo())).append(',')
                    .append(csv(issue.actualValue())).append(',')
                    .append(csv(issue.expectedValue())).append(',')
                    .append(csv(issue.humanText())).append('\n');
        }
        byte[] body = ("\uFEFF" + sb).getBytes(StandardCharsets.UTF_8);
        String filename = "biaojing-" + report.labelNo() + "-" + version + ".csv";
        return ResponseEntity.ok()
                .header(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=\"" + filename + "\"")
                .contentType(MediaType.parseMediaType("text/csv;charset=UTF-8"))
                .body(body);
    }

    @GetMapping("/statuses")
    public Result<List<String>> statuses() {
        return Result.ok(List.of(CheckStatus.PASSED.getLabel(), CheckStatus.MISMATCH.getLabel(),
                CheckStatus.NEED_VERIFY.getLabel(), CheckStatus.INSUFFICIENT.getLabel()));
    }

    private String csv(String value) {
        if (value == null) {
            return "";
        }
        String v = value.replace("\"", "\"\"");
        return "\"" + v + "\"";
    }
}
