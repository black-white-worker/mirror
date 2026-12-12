package com.biaojing.controller;

import com.biaojing.common.Result;
import com.biaojing.domain.dto.Dtos;
import com.biaojing.recognition.RecognitionMetricsService;
import com.biaojing.recognition.RecognitionService;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RequestPart;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.util.List;
import java.util.Map;

/**
 * 识别管线接口：一次上传返回图片层、字段层、原始层的完整视图。
 * 兼容老前端：/api/labels/image 仍保留，内部走同一条管线。
 */
@RestController
@RequestMapping("/api")
@RequiredArgsConstructor
public class RecognitionController {

    private final RecognitionService recognitionService;
    private final RecognitionMetricsService metricsService;

    @PostMapping("/recognition")
    public Result<Dtos.RecognitionView> recognize(
            @RequestPart("file") MultipartFile file,
            @RequestParam(required = false) String productName,
            @RequestParam(required = false) String category,
            @RequestParam(required = false) String skuCode,
            @RequestParam(required = false) String captureNote) throws IOException {
        return Result.ok(recognitionService.recognize(file.getBytes(), file.getOriginalFilename(),
                productName, category, skuCode, captureNote));
    }

    @GetMapping("/labels/{labelId}/image")
    public Result<Dtos.RecognitionView> image(@PathVariable Long labelId) {
        return Result.ok(recognitionService.viewOfLabel(labelId));
    }

    @GetMapping("/recognition/metrics")
    public Result<Map<String, Object>> metrics(@RequestParam(defaultValue = "100") int limit) {
        return Result.ok(metricsService.metrics(limit));
    }

    @GetMapping("/recognition/samples")
    public Result<List<Map<String, Object>>> samples(@RequestParam(defaultValue = "100") int limit) {
        return Result.ok(metricsService.samples(limit));
    }
}
