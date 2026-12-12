package com.biaojing.controller;

import com.biaojing.common.Result;
import com.biaojing.ocr.OcrProvider;
import com.biaojing.ocr.OcrResult;
import com.biaojing.recognition.OcrChain;
import com.biaojing.service.LedgerService;
import com.biaojing.storage.StorageService;
import lombok.RequiredArgsConstructor;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestPart;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.io.InputStream;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 文件与识别：图片走 StorageService，识别走 OcrProvider。
 * 两者都是可替换实现，接口层不关心背后是本地目录还是 MinIO、是 stub 还是真实模型。
 */
@RestController
@RequestMapping("/api")
@RequiredArgsConstructor
public class MediaController {

    private final StorageService storageService;
    private final OcrProvider ocrProvider;
    private final OcrChain ocrChain;
    private final LedgerService ledgerService;
    private final com.biaojing.common.JudgeSettings judgeSettings;

    @PostMapping("/files")
    public Result<Map<String, Object>> upload(@RequestPart("file") MultipartFile file) throws IOException {
        String key = storageService.put(file.getBytes(), file.getOriginalFilename(), file.getContentType());
        Map<String, Object> data = new LinkedHashMap<>();
        data.put("key", key);
        data.put("url", storageService.publicUrl(key));
        data.put("storage", storageService.type());
        return Result.ok(data);
    }

    @GetMapping("/files/{month}/{name}")
    public ResponseEntity<byte[]> download(@PathVariable String month, @PathVariable String name) {
        String key = month + "/" + name;
        try (InputStream in = storageService.get(key)) {
            byte[] bytes = in.readAllBytes();
            return ResponseEntity.ok()
                    .contentType(guessType(key))
                    .body(bytes);
        } catch (IOException e) {
            return ResponseEntity.notFound().build();
        }
    }

    @PostMapping("/ocr/recognize")
    public Result<OcrResult> recognize(@RequestPart("file") MultipartFile file) throws IOException {
        List<OcrResult.OcrField> fields = ocrProvider.recognize(file.getBytes(), file.getOriginalFilename());
        String warning = "stub".equals(ocrProvider.providerName())
                ? "当前为预置识别结果（stub），不是实时识别，请人工确认后再核对"
                : null;
        String raw = fields.stream()
                .map(f -> f.fieldLabel() + ":" + f.fieldValue())
                .reduce((a, b) -> a + " " + b)
                .orElse("");
        return Result.ok(new OcrResult(ocrProvider.providerName(), raw, fields, warning));
    }

    @GetMapping("/meta")
    public Result<Map<String, Object>> meta() {
        Map<String, Object> data = new LinkedHashMap<>();
        data.put("versions", List.of("2011", "2025"));
        data.put("implementDate", ledgerService.implementDate().toString());
        data.put("storage", storageService.type());
        data.put("ocr", ocrProvider.providerName());
        data.put("recognition", ocrChain.enabledSources());
        data.put("confidenceThreshold", judgeSettings.confidenceThreshold());
        data.put("statusLabels", List.of("已通过", "不一致", "需核实", "信息不足"));
        return Result.ok(data);
    }

    private MediaType guessType(String key) {
        String lower = key.toLowerCase();
        if (lower.endsWith(".png")) {
            return MediaType.IMAGE_PNG;
        }
        if (lower.endsWith(".jpg") || lower.endsWith(".jpeg")) {
            return MediaType.IMAGE_JPEG;
        }
        if (lower.endsWith(".webp")) {
            return MediaType.parseMediaType("image/webp");
        }
        if (lower.endsWith(".pdf")) {
            return MediaType.APPLICATION_PDF;
        }
        return MediaType.APPLICATION_OCTET_STREAM;
    }
}
