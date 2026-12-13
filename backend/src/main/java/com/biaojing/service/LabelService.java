package com.biaojing.service;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.biaojing.common.BizException;
import com.biaojing.common.JudgeSettings;
import com.biaojing.common.UserContext;
import com.biaojing.domain.dto.Dtos;
import com.biaojing.domain.entity.Label;
import com.biaojing.domain.entity.LabelField;
import com.biaojing.engine.TextFieldParser;
import com.biaojing.mapper.LabelFieldMapper;
import com.biaojing.mapper.LabelMapper;
import com.biaojing.ocr.OcrProvider;
import com.biaojing.ocr.OcrResult;
import com.biaojing.storage.StorageService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;

/**
 * 标签与字段的存取。四个入口（粘贴、逐项、图片、批量）最终都落到同一套结构化字段，
 * 这是“共用一套字段与规则引擎”的实现保证。
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class LabelService {

    private final LabelMapper labelMapper;
    private final LabelFieldMapper fieldMapper;
    private final TextFieldParser parser;
    private final OcrProvider ocrProvider;
    private final StorageService storageService;
    private final JudgeSettings judge;

    @Transactional
    public Label createFromText(Dtos.CheckRequest req) {
        if (req.rawText() == null || req.rawText().isBlank()) {
            throw new BizException("标签文字不能为空");
        }
        Label label = baseLabel(req);
        label.setSource(req.source() == null ? "TEXT" : req.source());
        label.setRawText(req.rawText());
        labelMapper.insert(label);

        List<LabelField> fields = parser.parse(req.rawText());
        saveFields(label.getId(), fields);
        return label;
    }

    @Transactional
    public Label createFromImage(byte[] image, String filename, Dtos.CheckRequest req) {
        String key = storageService.put(image, filename, null);
        Label label = baseLabel(req);
        label.setSource("IMAGE");
        label.setImageKey(key);
        labelMapper.insert(label);

        List<OcrResult.OcrField> ocrFields;
        try {
            ocrFields = ocrProvider.recognize(image, filename);
        } catch (BizException e) {
            // 识别失败不阻断：留空字段，让人工录入接手，主链路仍能走完
            log.warn("OCR 识别失败，降级为手动录入: {}", e.getMessage());
            ocrFields = List.of();
        }

        List<LabelField> fields = new ArrayList<>();
        for (OcrResult.OcrField f : ocrFields) {
            LabelField lf = new LabelField();
            lf.setLabelId(label.getId());
            lf.setFieldKey(f.fieldKey());
            lf.setFieldLabel(f.fieldLabel());
            lf.setFieldValue(buildValue(f));
            lf.setUnit(f.unit());
            lf.setNumericValue(parseNumeric(f.fieldValue()));
            lf.setConfidence(BigDecimal.valueOf(f.confidence() == null ? 0.5 : f.confidence()));
            lf.setBboxX(f.bboxX());
            lf.setBboxY(f.bboxY());
            lf.setBboxW(f.bboxW());
            lf.setBboxH(f.bboxH());
            lf.setImagePage(0);
            lf.setManualCorrected(0);
            fields.add(lf);
        }
        saveFields(label.getId(), fields);
        return label;
    }

    public List<Label> list() {
        Long ownerId = UserContext.userIdOrNull();
        var query = Wrappers.<Label>lambdaQuery().orderByDesc(Label::getId);
        // 没有登录上下文（单测直接调 Service）时不过滤，保持原有语义
        if (ownerId != null) {
            query.eq(Label::getOwnerId, ownerId);
        }
        return labelMapper.selectList(query);
    }

    public Label get(Long id) {
        Label label = labelMapper.selectById(id);
        if (label == null) {
            throw new BizException(404, "标签不存在: " + id);
        }
        Long ownerId = UserContext.userIdOrNull();
        if (ownerId != null && label.getOwnerId() != null && !ownerId.equals(label.getOwnerId())) {
            // 不区分“不存在”和“不是你的”，避免用 id 探测别人的数据
            throw new BizException(404, "标签不存在: " + id);
        }
        return label;
    }

    public List<LabelField> fields(Long labelId) {
        return fieldMapper.selectList(Wrappers.<LabelField>lambdaQuery()
                .eq(LabelField::getLabelId, labelId)
                .orderByAsc(LabelField::getId));
    }

    public List<Dtos.FieldView> fieldViews(Long labelId) {
        List<Dtos.FieldView> views = new ArrayList<>();
        double threshold = judge.confidenceThreshold();
        for (LabelField f : fields(labelId)) {
            boolean low = f.getConfidence() != null && f.getConfidence().doubleValue() < threshold;
            views.add(new Dtos.FieldView(f.getId(), f.getFieldKey(), f.getFieldLabel(),
                    f.getFieldValue(), f.getUnit(),
                    f.getNumericValue() == null ? null : f.getNumericValue().toPlainString(),
                    f.getConfidence() == null ? null : f.getConfidence().toPlainString(),
                    f.getBboxX(), f.getBboxY(), f.getBboxW(), f.getBboxH(),
                    f.getManualCorrected() != null && f.getManualCorrected() == 1, low));
        }
        return views;
    }

    /** 人工修改字段：置信度置 1，标记为已修正，供“修正后重算”使用 */
    @Transactional
    public LabelField updateField(Long labelId, String fieldKey, String value) {
        LabelField exists = fieldMapper.selectOne(Wrappers.<LabelField>lambdaQuery()
                .eq(LabelField::getLabelId, labelId)
                .eq(LabelField::getFieldKey, fieldKey)
                .last("limit 1"));
        if (exists == null) {
            exists = new LabelField();
            exists.setLabelId(labelId);
            exists.setFieldKey(fieldKey);
            exists.setFieldLabel(fieldKey);
            exists.setImagePage(0);
            exists.setManualCorrected(1);
            exists.setConfidence(BigDecimal.ONE);
            exists.setFieldValue(value);
            exists.setNumericValue(parseNumeric(value));
            fieldMapper.insert(exists);
            return exists;
        }
        exists.setFieldValue(value);
        exists.setNumericValue(parseNumeric(value));
        exists.setManualCorrected(1);
        exists.setConfidence(BigDecimal.ONE);
        fieldMapper.updateById(exists);
        return exists;
    }

    /** 人工修正后保存：只更新该字段，不重建整套字段，避免冲掉其他字段的识别来源 */
    @Transactional
    public void saveField(LabelField field) {
        fieldMapper.updateById(field);
    }

    /**
     * 整改模拟用：返回"假如把该字段改成 value"之后的字段集合，不落库。
     * 模拟必须可以反复试，点一次整改就把标签改掉是错的；
     * 真要保存，走 updateField + 重新 check。
     */
    public List<LabelField> previewFields(Long labelId, String fieldKey, String value) {
        List<LabelField> list = fields(labelId);
        boolean hit = false;
        for (LabelField f : list) {
            if (fieldKey != null && fieldKey.equals(f.getFieldKey())) {
                f.setFieldValue(value);
                f.setNumericValue(parseNumeric(value));
                f.setManualCorrected(1);
                f.setConfidence(BigDecimal.ONE);
                hit = true;
            }
        }
        if (!hit) {
            LabelField nf = new LabelField();
            nf.setLabelId(labelId);
            nf.setFieldKey(fieldKey);
            nf.setFieldLabel(fieldKey);
            nf.setFieldValue(value);
            nf.setNumericValue(parseNumeric(value));
            nf.setConfidence(BigDecimal.ONE);
            nf.setManualCorrected(1);
            nf.setImagePage(0);
            list.add(nf);
        }
        return list;
    }

    @Transactional
    public void saveFields(Long labelId, List<LabelField> fields) {
        fieldMapper.delete(Wrappers.<LabelField>lambdaQuery().eq(LabelField::getLabelId, labelId));
        for (LabelField f : fields) {
            f.setId(null);
            f.setLabelId(labelId);
            if (f.getConfidence() == null) {
                f.setConfidence(BigDecimal.ONE);
            }
            if (f.getManualCorrected() == null) {
                f.setManualCorrected(0);
            }
            if (f.getImagePage() == null) {
                f.setImagePage(0);
            }
            fieldMapper.insert(f);
        }
    }

    private Label baseLabel(Dtos.CheckRequest req) {
        Label label = new Label();
        label.setOwnerId(UserContext.userIdOrNull());
        label.setLabelNo(req.labelNo() == null || req.labelNo().isBlank()
                ? "L-" + System.currentTimeMillis() : req.labelNo());
        label.setProductName(req.productName());
        label.setCategory(req.category());
        label.setSkuCode(req.skuCode());
        label.setNetContent(req.netContent());
        label.setSkuCode(req.skuCode());
        label.setStatus("DRAFT");
        if (req.productionDate() != null && !req.productionDate().isBlank()) {
            try {
                label.setProductionDate(LocalDate.parse(req.productionDate()));
            } catch (Exception ignore) {
                // 日期格式不合规留给规则判定，不在这里抛错
            }
        }
        label.setShelfLifeDays(req.shelfLifeDays());
        return label;
    }

    private String buildValue(OcrResult.OcrField f) {
        // 识别结果里的值与单位分列存，拼在一起反而是重复，这里只透传原值
        return f.fieldValue();
    }

    private BigDecimal parseNumeric(String value) {
        if (value == null) {
            return null;
        }
        String cleaned = value.replaceAll("[^0-9.\\-]", "");
        if (cleaned.isBlank() || "-".equals(cleaned) || ".".equals(cleaned)) {
            return null;
        }
        try {
            return new BigDecimal(cleaned);
        } catch (NumberFormatException e) {
            return null;
        }
    }
}
