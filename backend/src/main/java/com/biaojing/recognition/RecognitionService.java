package com.biaojing.recognition;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.biaojing.common.BizException;
import com.biaojing.common.JudgeSettings;
import com.biaojing.domain.dto.Dtos;
import com.biaojing.domain.entity.Label;
import com.biaojing.domain.entity.LabelField;
import com.biaojing.domain.entity.LabelImage;
import com.biaojing.domain.entity.OcrCall;
import com.biaojing.mapper.LabelFieldMapper;
import com.biaojing.mapper.LabelImageMapper;
import com.biaojing.mapper.LabelMapper;
import com.biaojing.mapper.OcrCallMapper;
import com.biaojing.storage.StorageService;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.security.MessageDigest;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;

/**
 * 识别管线编排：校验 → 落盘 → 矫正压缩 → 降级链识别 → 结构化 → 坐标回原图 → 三层落库。
 *
 * <p>这一层只做编排，具体算法在 ImageProcessor / OcrChain / LabelStructurer；
 * 换云厂商、换本地模型、换存储都不改这里。</p>
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class RecognitionService {

    private static final DateTimeFormatter TS = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");

    private final LabelMapper labelMapper;
    private final LabelFieldMapper fieldMapper;
    private final LabelImageMapper imageMapper;
    private final OcrCallMapper callMapper;
    private final StorageService storageService;
    private final ImageProcessor imageProcessor;
    private final OcrChain ocrChain;
    private final LabelStructurer structurer;
    private final OcrCache cache;
    private final RecognitionSettings settings;
    private final JudgeSettings judge;
    private final ObjectMapper json;

    /**
     * 上传一张标签照片并走完整管线。
     *
     * @param productName 可空；为空时标签名用“图片标签”
     * @param captureNote 可空；拍摄条件备注，复盘用
     */
    @Transactional
    public Dtos.RecognitionView recognize(byte[] bytes, String filename, String productName,
                                          String category, String skuCode, String captureNote) {
        long started = System.currentTimeMillis();
        validate(bytes);
        String hash = sha256(bytes);

        PreparedImage prepared = imageProcessor.prepare(bytes);
        String originalKey = storageService.put(bytes, safeName(filename, "original.jpg"), null);
        String processedKey = storageService.put(prepared.processedBytes(), "processed.jpg", "image/jpeg");

        // 质量不合格：只落图片层，不建标签、不调 OCR，页面提示重拍
        if (!prepared.quality().passed()) {
            LabelImage image = saveImage(null, originalKey, processedKey, prepared, captureNote,
                    "NONE", null);
            stamp(image, started);
            return view(null, null, image, prepared, List.of(), List.of(), "NONE", true,
                    prepared.quality().advice());
        }

        OcrChain.OcrOutcome outcome = recognizeWithCache(hash, prepared);
        List<StructuredField> structured = structure(outcome.response());

        if (structured.isEmpty()) {
            LabelImage image = saveImage(null, originalKey, processedKey, prepared, captureNote,
                    outcome.dataSource(), outcome.response().requestId());
            List<OcrCall> calls = saveCalls(null, image.getId(), hash, outcome);
            stamp(image, started);
            return view(null, null, image, prepared, List.of(), calls, outcome.dataSource(), true,
                    outcome.degraded() ? outcome.degradeReason() : "未识别到字段，请人工录入");
        }

        Label label = createLabel(productName, category, skuCode, originalKey, outcome, structured);
        LabelImage image = saveImage(label.getId(), originalKey, processedKey, prepared, captureNote,
                outcome.dataSource(), outcome.response().requestId());
        List<LabelField> fields = saveFields(label.getId(), image.getId(), structured,
                prepared.transform(), outcome.response().provider());
        List<OcrCall> calls = saveCalls(label.getId(), image.getId(), hash, outcome);
        stamp(image, started);

        return view(label, fields, image, prepared, toFieldViews(fields), calls, outcome.dataSource(),
                outcome.degraded(), outcome.degradeReason());
    }

    /** 读取某个标签最近一次图片档案；纯文字标签没有图片，图片是可选素材 */
    public Dtos.RecognitionView viewOfLabel(Long labelId) {
        LabelImage image = imageMapper.selectOne(Wrappers.<LabelImage>lambdaQuery()
                .eq(LabelImage::getLabelId, labelId)
                .orderByDesc(LabelImage::getId)
                .last("limit 1"));
        if (image == null) {
            Label label = labelMapper.selectById(labelId);
            if (label == null) {
                throw new BizException(404, "标签不存在: " + labelId);
            }
            List<LabelField> fields = fieldMapper.selectList(Wrappers.<LabelField>lambdaQuery()
                    .eq(LabelField::getLabelId, labelId)
                    .orderByAsc(LabelField::getId));
            return new Dtos.RecognitionView(label.getId(), label.getLabelNo(), null, null,
                    toFieldViews(fields),
                    label.getSource() == null ? "TEXT" : label.getSource(),
                    false, null, null,
                    "该标签按文字录入，没有图片档案。图片是可选素材，不影响规则核对。",
                    List.of());
        }
        Label label = labelMapper.selectById(labelId);
        List<LabelField> fields = fieldMapper.selectList(Wrappers.<LabelField>lambdaQuery()
                .eq(LabelField::getLabelId, labelId)
                .orderByAsc(LabelField::getId));
        List<OcrCall> calls = callMapper.selectList(Wrappers.<OcrCall>lambdaQuery()
                .eq(OcrCall::getImageId, image.getId())
                .orderByAsc(OcrCall::getId));
        ImageTransform transform = toTransform(image);
        PreparedImage prepared = new PreparedImage(null, null, transform, QualityReport.ok(),
                image.getRectified() != null && image.getRectified() == 1, image.getDegradeReason(),
                image.getProcessedWidth() == null ? 0 : image.getProcessedWidth(),
                image.getProcessedHeight() == null ? 0 : image.getProcessedHeight(),
                Map.of());
        return view(label, fields, image, prepared, toFieldViews(fields), calls,
                image.getDataSource(), false, image.getDegradeReason());
    }

    // ------------------------------------------------------------------ 识别与缓存

    private OcrChain.OcrOutcome recognizeWithCache(String hash, PreparedImage prepared) {
        if (settings.cacheEnabled()) {
            OcrChain.OcrOutcome cached = cache.get(hash);
            if (cached != null) {
                log.info("识别缓存命中: {}", hash.substring(0, 12));
                return cached;
            }
        }
        OcrChain.OcrOutcome outcome = ocrChain.recognize(prepared.processedBytes(), "processed.jpg",
                prepared.processedWidth(), prepared.processedHeight());
        if (settings.cacheEnabled() && outcome.response().usable()) {
            cache.put(hash, outcome);
        }
        return outcome;
    }

    private List<StructuredField> structure(OcrResponse response) {
        if (response == null || !response.usable()) {
            return List.of();
        }
        if (response.fields() != null && !response.fields().isEmpty()) {
            return response.fields();
        }
        return structurer.structure(response.words());
    }

    // ------------------------------------------------------------------ 落库

    private Label createLabel(String productName, String category, String skuCode, String imageKey,
                              OcrChain.OcrOutcome outcome, List<StructuredField> fields) {
        Label label = new Label();
        label.setOwnerId(com.biaojing.common.UserContext.userIdOrNull());
        label.setLabelNo("L-" + System.currentTimeMillis());
        label.setProductName(productName == null || productName.isBlank() ? "图片标签" : productName);
        label.setCategory(category);
        label.setSkuCode(skuCode);
        label.setNetContent(fields.stream()
                .filter(f -> "net_content".equals(f.fieldKey()))
                .map(StructuredField::fieldValue).findFirst().orElse(null));
        label.setImageKey(imageKey);
        label.setSource("IMAGE");
        label.setStatus("DRAFT");
        label.setRawText(fields.stream().map(StructuredField::rawText)
                .filter(t -> t != null && !t.isBlank())
                .reduce((a, b) -> a + "\n" + b).orElse(null));
        labelMapper.insert(label);
        return label;
    }

    private LabelImage saveImage(Long labelId, String originalKey, String processedKey,
                                 PreparedImage prepared, String captureNote, String dataSource,
                                 String requestId) {
        ImageTransform t = prepared.transform();
        LabelImage image = new LabelImage();
        image.setLabelId(labelId);
        image.setOriginalKey(originalKey);
        image.setProcessedKey(processedKey);
        image.setRectifiedKey(prepared.rectified() ? processedKey : originalKey);
        image.setOriginalWidth(t.originalWidth());
        image.setOriginalHeight(t.originalHeight());
        image.setProcessedWidth(prepared.processedWidth());
        image.setProcessedHeight(prepared.processedHeight());
        image.setScale(BigDecimal.valueOf(t.scale()));
        image.setMatrixJson(write(t.matrix()));
        image.setCropX(BigDecimal.valueOf(t.cropX()));
        image.setCropY(BigDecimal.valueOf(t.cropY()));
        image.setCompressRatio(BigDecimal.valueOf(t.compressRatio()));
        image.setRectified(prepared.rectified() ? 1 : 0);
        image.setDegradeReason(prepared.degradeReason());
        image.setQualityJson(write(prepared.quality()));
        image.setQualityAdvice(prepared.quality().advice());
        image.setCaptureNote(captureNote);
        image.setStageMsJson(write(prepared.stageMs()));
        image.setDataSource(dataSource);
        image.setOcrRequestId(requestId);
        imageMapper.insert(image);
        return image;
    }

    private List<LabelField> saveFields(Long labelId, Long imageId, List<StructuredField> structured,
                                        ImageTransform transform, String engine) {
        List<LabelField> saved = new ArrayList<>();
        for (StructuredField f : structured) {
            LabelField entity = new LabelField();
            entity.setLabelId(labelId);
            entity.setImageId(imageId);
            entity.setFieldKey(f.fieldKey());
            entity.setFieldLabel(f.fieldLabel());
            entity.setFieldValue(f.fieldValue());
            entity.setRawText(trim(f.rawText(), 1000));
            entity.setUnit(f.unit());
            entity.setNumericValue(f.numericValue());
            entity.setConfidence(BigDecimal.valueOf(f.confidence()));
            entity.setSource("AUTO");
            entity.setEngine(engine);
            entity.setImagePage(0);
            entity.setManualCorrected(0);

            if (f.polygon() != null && f.polygon().size() == 4) {
                List<ImageTransform.Point> original = transform.toOriginal(f.polygon());
                entity.setBboxJson(writePoints(original));
                int[] box = transform.toOriginalBox(f.polygon());
                entity.setBboxX(box[0]);
                entity.setBboxY(box[1]);
                entity.setBboxW(box[2]);
                entity.setBboxH(box[3]);
            }
            fieldMapper.insert(entity);
            saved.add(entity);
        }
        return saved;
    }

    private List<OcrCall> saveCalls(Long labelId, Long imageId, String hash,
                                    OcrChain.OcrOutcome outcome) {
        List<OcrCall> saved = new ArrayList<>();
        for (OcrResponse r : outcome.attempts()) {
            OcrCall call = new OcrCall();
            call.setLabelId(labelId);
            call.setImageId(imageId);
            call.setProvider(r.provider());
            call.setRequestId(r.requestId());
            call.setHttpStatus(r.httpStatus());
            call.setElapsedMs(r.elapsedMs());
            call.setSuccess(r.success() ? 1 : 0);
            call.setError(r.error());
            call.setRawJson(r.rawJson());
            call.setImageHash(hash);
            call.setCalledAt(LocalDateTime.now());
            callMapper.insert(call);
            saved.add(call);
        }
        return saved;
    }

    // ------------------------------------------------------------------ 视图

    private Dtos.RecognitionView view(Label label, List<LabelField> fields, LabelImage image,
                                      PreparedImage prepared, List<Dtos.RecognitionFieldView> views,
                                      List<OcrCall> calls, String dataSource, boolean degraded,
                                      String degradeReason) {
        Dtos.ImageLayerView layer = new Dtos.ImageLayerView(image.getId(), image.getOriginalKey(),
                storageService.publicUrl(image.getOriginalKey()), image.getRectifiedKey(),
                image.getRectifiedKey() == null ? null : storageService.publicUrl(image.getRectifiedKey()),
                image.getProcessedKey(), image.getOriginalWidth(), image.getOriginalHeight(),
                image.getProcessedWidth(), image.getProcessedHeight(),
                image.getRectified() != null && image.getRectified() == 1,
                image.getDegradeReason(), image.getQualityJson(), image.getQualityAdvice(),
                image.getDataSource(), image.getCaptureNote());

        ImageTransform t = prepared.transform();
        Dtos.TransformView transform = new Dtos.TransformView(t.scale(), toList(t.matrix()),
                t.cropX(), t.cropY(), t.compressRatio());

        List<Dtos.OcrCallView> callViews = calls.stream()
                .map(c -> new Dtos.OcrCallView(c.getId(), c.getProvider(), c.getRequestId(),
                        c.getHttpStatus(), c.getElapsedMs() == null ? 0 : c.getElapsedMs(),
                        c.getSuccess() != null && c.getSuccess() == 1, c.getError(),
                        c.getCalledAt() == null ? null : c.getCalledAt().format(TS)))
                .toList();

        String warning = switch (dataSource == null ? "NONE" : dataSource) {
            case "PRESET" -> "当前数据来源：预置结果，不是实时识别；请人工确认后再核对";
            case "LOCAL" -> "当前数据来源：本地 OCR；置信度不足的字段已标黄";
            case "CLOUD" -> degraded ? "云识别失败，已降级；请核对字段" : null;
            default -> "未获得可用识别结果，请人工录入";
        };
        return new Dtos.RecognitionView(label == null ? null : label.getId(),
                label == null ? null : label.getLabelNo(), layer, transform, views, dataSource,
                degraded, degradeReason, image.getQualityAdvice(), warning, callViews);
    }

    private List<Dtos.RecognitionFieldView> toFieldViews(List<LabelField> fields) {
        double threshold = judge.confidenceThreshold();
        List<Dtos.RecognitionFieldView> out = new ArrayList<>();
        for (LabelField f : fields) {
            boolean low = f.getConfidence() != null && f.getConfidence().doubleValue() < threshold;
            out.add(new Dtos.RecognitionFieldView(f.getId(), f.getFieldKey(), f.getFieldLabel(),
                    f.getRawText(), f.getFieldValue(), f.getUnit(),
                    f.getNumericValue() == null ? null : f.getNumericValue().toPlainString(),
                    f.getConfidence() == null ? null : f.getConfidence().toPlainString(),
                    f.getSource(), f.getEngine(), readPoints(f.getBboxJson()),
                    f.getBboxX(), f.getBboxY(), f.getBboxW(), f.getBboxH(),
                    f.getManualCorrected() != null && f.getManualCorrected() == 1, low));
        }
        return out;
    }

    private ImageTransform toTransform(LabelImage image) {
        double[] matrix = new double[]{1, 0, 0, 0, 1, 0, 0, 0, 1};
        try {
            if (image.getMatrixJson() != null) {
                matrix = json.readValue(image.getMatrixJson(), double[].class);
            }
        } catch (Exception ignore) {
            // 矩阵坏了就退化为单位阵，坐标会偏但不至于 500
        }
        return new ImageTransform(image.getScale() == null ? 1 : image.getScale().doubleValue(),
                matrix, image.getCropX() == null ? 0 : image.getCropX().doubleValue(),
                image.getCropY() == null ? 0 : image.getCropY().doubleValue(),
                image.getCompressRatio() == null ? 1 : image.getCompressRatio().doubleValue(),
                image.getOriginalWidth() == null ? 0 : image.getOriginalWidth(),
                image.getOriginalHeight() == null ? 0 : image.getOriginalHeight());
    }

    // ------------------------------------------------------------------ 工具

    private void validate(byte[] bytes) {
        if (bytes == null || bytes.length == 0) {
            throw new BizException(400, "图片为空");
        }
        if (bytes.length > settings.maxBytes()) {
            throw new BizException(400, "图片超过 " + (settings.maxBytes() / 1024 / 1024) + "MB 上限");
        }
        boolean jpeg = bytes.length > 3 && (bytes[0] & 0xFF) == 0xFF && (bytes[1] & 0xFF) == 0xD8;
        boolean png = bytes.length > 8 && (bytes[0] & 0xFF) == 0x89 && bytes[1] == 'P';
        if (!jpeg && !png) {
            throw new BizException(400, "只支持 JPG 或 PNG");
        }
    }

    private String sha256(byte[] bytes) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes));
        } catch (Exception e) {
            return Integer.toHexString(bytes.length);
        }
    }

    private String safeName(String filename, String fallback) {
        return filename == null || filename.isBlank() ? fallback : filename;
    }

    private void stamp(LabelImage image, long started) {
        image.setTotalMs(System.currentTimeMillis() - started);
        imageMapper.updateById(image);
    }

    private String write(Object value) {
        try {
            return json.writeValueAsString(value);
        } catch (Exception e) {
            return null;
        }
    }

    private String writePoints(List<ImageTransform.Point> points) {
        List<Map<String, Double>> list = new ArrayList<>();
        for (ImageTransform.Point p : points) {
            list.add(Map.of("x", round(p.x()), "y", round(p.y())));
        }
        return write(list);
    }

    private List<Dtos.PointView> readPoints(String bboxJson) {
        if (bboxJson == null || bboxJson.isBlank()) {
            return List.of();
        }
        try {
            List<Map<String, Double>> raw = json.readValue(bboxJson,
                    json.getTypeFactory().constructCollectionType(List.class, Map.class));
            List<Dtos.PointView> out = new ArrayList<>();
            for (Map<String, Double> p : raw) {
                out.add(new Dtos.PointView(p.get("x"), p.get("y")));
            }
            return out;
        } catch (Exception e) {
            return List.of();
        }
    }

    private List<Double> toList(double[] values) {
        List<Double> list = new ArrayList<>(values.length);
        for (double v : values) {
            list.add(v);
        }
        return list;
    }

    private static double round(double v) {
        return Math.round(v * 100.0) / 100.0;
    }

    private static String trim(String v, int max) {
        if (v == null) {
            return null;
        }
        return v.length() <= max ? v : v.substring(0, max);
    }
}
