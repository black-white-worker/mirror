package com.biaojing.recognition;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.biaojing.domain.entity.LabelImage;
import com.biaojing.domain.entity.OcrCall;
import com.biaojing.mapper.LabelImageMapper;
import com.biaojing.mapper.OcrCallMapper;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 性能口径：只报实测，不报“理论值”。
 * 端到端 P50/P95 来自 label_image.total_ms，各阶段耗时来自 stage_ms_json，
 * OCR 段单独用 ocr_call.elapsed_ms 校准（含重试的那一次）。
 */
@Service
@RequiredArgsConstructor
public class RecognitionMetricsService {

    private final LabelImageMapper imageMapper;
    private final OcrCallMapper callMapper;
    private final ObjectMapper json;

    public Map<String, Object> metrics(int limit) {
        int n = Math.max(1, Math.min(limit, 500));
        List<LabelImage> images = imageMapper.selectList(Wrappers.<LabelImage>lambdaQuery()
                .isNotNull(LabelImage::getTotalMs)
                .orderByDesc(LabelImage::getId)
                .last("limit " + n));
        List<Long> totals = images.stream().map(LabelImage::getTotalMs).sorted().toList();

        Map<String, Long> stageSum = new LinkedHashMap<>();
        Map<String, Integer> stageCount = new LinkedHashMap<>();
        for (LabelImage image : images) {
            if (image.getStageMsJson() == null) {
                continue;
            }
            try {
                Map<String, Object> stages = json.readValue(image.getStageMsJson(),
                        json.getTypeFactory().constructMapType(Map.class, String.class, Object.class));
                for (Map.Entry<String, Object> e : stages.entrySet()) {
                    long ms = ((Number) e.getValue()).longValue();
                    stageSum.merge(e.getKey(), ms, Long::sum);
                    stageCount.merge(e.getKey(), 1, Integer::sum);
                }
            } catch (Exception ignore) {
                // 老数据没有阶段耗时，跳过，不影响 P50/P95
            }
        }
        Map<String, Long> stageAvg = new LinkedHashMap<>();
        for (String key : stageSum.keySet()) {
            stageAvg.put(key, stageSum.get(key) / Math.max(1, stageCount.get(key)));
        }

        List<OcrCall> calls = callMapper.selectList(Wrappers.<OcrCall>lambdaQuery()
                .eq(OcrCall::getSuccess, 1)
                .orderByDesc(OcrCall::getId)
                .last("limit " + n));
        long ocrAvg = calls.isEmpty() ? 0 : Math.round(calls.stream()
                .mapToLong(c -> c.getElapsedMs() == null ? 0 : c.getElapsedMs()).average().orElse(0));

        Map<String, Object> out = new LinkedHashMap<>();
        out.put("samples", totals.size());
        out.put("p50Ms", percentile(totals, 0.50));
        out.put("p95Ms", percentile(totals, 0.95));
        out.put("stageAvgMs", stageAvg);
        out.put("ocrAvgMs", ocrAvg);
        out.put("params", Map.of("longEdge", ImageProcessor.LONG_EDGE,
                "targetMaxKb", ImageProcessor.TARGET_MAX_BYTES / 1024,
                "note", "本机实测；服务器指标需在 2 核环境复测并记录带宽"));
        return out;
    }

    /** 最近秩法，样本少于 20 条时只作趋势参考，不写进答辩结论 */
    static long percentile(List<Long> sorted, double p) {
        if (sorted.isEmpty()) {
            return 0;
        }
        int index = (int) Math.ceil(p * sorted.size()) - 1;
        index = Math.max(0, Math.min(sorted.size() - 1, index));
        return sorted.get(index);
    }

    /** 供实验脚本使用：返回每张图的明细，便于导出 CSV 双人标注 */
    public List<Map<String, Object>> samples(int limit) {
        int n = Math.max(1, Math.min(limit, 1000));
        List<LabelImage> images = imageMapper.selectList(Wrappers.<LabelImage>lambdaQuery()
                .orderByDesc(LabelImage::getId).last("limit " + n));
        List<Map<String, Object>> rows = new ArrayList<>();
        for (LabelImage image : images) {
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("imageId", image.getId());
            row.put("labelId", image.getLabelId());
            row.put("dataSource", image.getDataSource());
            row.put("rectified", image.getRectified());
            row.put("totalMs", image.getTotalMs());
            row.put("qualityAdvice", image.getQualityAdvice());
            rows.add(row);
        }
        return rows;
    }
}
