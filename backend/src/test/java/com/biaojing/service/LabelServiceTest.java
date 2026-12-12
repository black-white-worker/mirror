package com.biaojing.service;

import com.biaojing.common.BizException;
import com.biaojing.common.JudgeSettings;
import com.biaojing.domain.dto.Dtos;
import com.biaojing.domain.entity.Label;
import com.biaojing.domain.entity.LabelField;
import com.biaojing.engine.TextFieldParser;
import com.biaojing.mapper.LabelFieldMapper;
import com.biaojing.mapper.LabelMapper;
import com.biaojing.ocr.OcrProvider;
import com.biaojing.ocr.OcrResult;
import com.biaojing.storage.StorageService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 标签与字段存取的回归测试。
 * 四个入口（粘贴、逐项、图片、批量）都必须落到同一套字段；
 * 整改模拟绝不能写库——这是"可以反复试"的前提。
 */
class LabelServiceTest {

    private LabelMapper labelMapper;
    private LabelFieldMapper fieldMapper;
    private OcrProvider ocrProvider;
    private StorageService storageService;
    private LabelService service;

    @BeforeEach
    void setUp() {
        labelMapper = mock(LabelMapper.class);
        fieldMapper = mock(LabelFieldMapper.class);
        ocrProvider = mock(OcrProvider.class);
        storageService = mock(StorageService.class);
        service = new LabelService(labelMapper, fieldMapper, new TextFieldParser(), ocrProvider,
                storageService, new JudgeSettings(0.85, "2027-03-16"));

        when(labelMapper.insert(any(Label.class))).thenAnswer(inv -> {
            inv.getArgument(0, Label.class).setId(7L);
            return 1;
        });
    }

    @Test
    @DisplayName("createFromText：文字解析成字段后整批落库，来源记为 TEXT")
    void createFromTextSavesParsedFields() {
        Dtos.CheckRequest req = new Dtos.CheckRequest(null, "酥皮桃酥", "糕点", "SKU-1",
                "200g", "2027-02-10", 180, null, null,
                "酥皮桃酥 净含量：200g 配料：小麦粉、白砂糖、零添加防腐剂 生产日期：2027-02-10 保质期：6个月");

        Label label = service.createFromText(req);

        assertThat(label.getId()).isEqualTo(7L);
        assertThat(label.getLabelNo()).startsWith("L-");
        assertThat(label.getSource()).isEqualTo("TEXT");
        assertThat(label.getProductionDate().toString()).isEqualTo("2027-02-10");
        verify(fieldMapper).delete(any());
        verify(fieldMapper, org.mockito.Mockito.atLeast(3)).insert(any(LabelField.class));
    }

    @Test
    @DisplayName("createFromText：空文字直接拒绝，不产生半个标签")
    void createFromTextRejectsBlank() {
        Dtos.CheckRequest req = new Dtos.CheckRequest(null, "空标签", "糕点", null,
                null, null, null, null, null, "   ");
        assertThatThrownBy(() -> service.createFromText(req))
                .isInstanceOf(BizException.class).hasMessageContaining("不能为空");
        verify(labelMapper, never()).insert(any(Label.class));
    }

    @Test
    @DisplayName("createFromImage：OCR 挂了也照常建标签，留空字段给人补，不阻断主链路")
    void createFromImageDegradesWhenOcrFails() {
        when(storageService.put(any(), anyString(), any())).thenReturn("202612/pic.jpg");
        when(ocrProvider.recognize(any(), anyString())).thenThrow(new BizException(502, "OCR 超时"));

        Label label = service.createFromImage(new byte[]{1, 2, 3}, "pic.jpg",
                new Dtos.CheckRequest(null, "图片标签", "糕点", null, null, null, null, null, null, null));

        assertThat(label.getSource()).isEqualTo("IMAGE");
        assertThat(label.getImageKey()).isEqualTo("202612/pic.jpg");
        verify(fieldMapper).delete(any());
        verify(fieldMapper, never()).insert(any(LabelField.class));
    }

    @Test
    @DisplayName("createFromImage：识别出的字段带坐标与置信度，低置信度原样保留交给判定层")
    void createFromImageKeepsBboxAndConfidence() {
        when(storageService.put(any(), anyString(), any())).thenReturn("202612/pic.jpg");
        when(ocrProvider.recognize(any(), anyString())).thenReturn(List.of(
                new OcrResult.OcrField("energy", "能量", "2100", "kJ", 0.78, 10, 20, 100, 30)));

        service.createFromImage(new byte[]{1}, "pic.jpg",
                new Dtos.CheckRequest(null, "图片标签", "糕点", null, null, null, null, null, null, null));

        org.mockito.ArgumentCaptor<LabelField> captor =
                org.mockito.ArgumentCaptor.forClass(LabelField.class);
        verify(fieldMapper).insert(captor.capture());
        LabelField saved = captor.getValue();
        assertThat(saved.getFieldKey()).isEqualTo("energy");
        assertThat(saved.getConfidence()).isEqualByComparingTo("0.78");
        assertThat(saved.getBboxX()).isEqualTo(10);
        assertThat(saved.getNumericValue()).isEqualByComparingTo("2100");
    }

    @Test
    @DisplayName("updateField：改已有字段后置信度抬到 1、标记人工修正、数值重算")
    void updateExistingField() {
        LabelField exists = field("sugar", "3", "g");
        exists.setId(11L);
        when(fieldMapper.selectOne(any())).thenReturn(exists);

        LabelField updated = service.updateField(1L, "sugar", "2.1g");

        assertThat(updated.getFieldValue()).isEqualTo("2.1g");
        assertThat(updated.getNumericValue()).isEqualByComparingTo("2.1");
        assertThat(updated.getConfidence()).isEqualByComparingTo("1");
        assertThat(updated.getManualCorrected()).isEqualTo(1);
        verify(fieldMapper).updateById(exists);
    }

    @Test
    @DisplayName("updateField：字段原本没有就新建一条，而不是静默丢弃")
    void createMissingField() {
        when(fieldMapper.selectOne(any())).thenReturn(null);

        LabelField created = service.updateField(1L, "shelf_life_end", "2028-04-01");

        assertThat(created.getFieldKey()).isEqualTo("shelf_life_end");
        assertThat(created.getManualCorrected()).isEqualTo(1);
        verify(fieldMapper).insert(created);
    }

    @Test
    @DisplayName("previewFields：只改内存副本，绝不写库；字段不存在时临时补一条")
    void previewFieldsNeverWrites() {
        LabelField sugar = field("sugar", "8.5", "g");
        when(fieldMapper.selectList(any())).thenReturn(new ArrayList<>(List.of(sugar)));

        List<LabelField> preview = service.previewFields(1L, "sugar", "0.4g");
        assertThat(preview.get(0).getFieldValue()).isEqualTo("0.4g");
        assertThat(preview.get(0).getConfidence()).isEqualByComparingTo("1");

        List<LabelField> appended = service.previewFields(1L, "sodium_nrv", "1%");
        assertThat(appended).hasSize(2);
        assertThat(appended.get(1).getFieldKey()).isEqualTo("sodium_nrv");

        verify(fieldMapper, never()).insert(any(LabelField.class));
        verify(fieldMapper, never()).updateById(any(LabelField.class));
        verify(fieldMapper, never()).delete(any());
    }

    @Test
    @DisplayName("fieldViews：低于阈值标 lowConfidence，人工改过的字段不再标")
    void fieldViewsFlagLowConfidence() {
        LabelField low = field("energy", "2100", "kJ");
        low.setConfidence(new BigDecimal("0.78"));
        LabelField high = field("protein", "6.5", "g");
        high.setConfidence(new BigDecimal("0.99"));
        LabelField manual = field("fat", "24", "g");
        manual.setConfidence(BigDecimal.ONE);
        manual.setManualCorrected(1);
        when(fieldMapper.selectList(any())).thenReturn(List.of(low, high, manual));

        List<Dtos.FieldView> views = service.fieldViews(1L);

        assertThat(views.get(0).lowConfidence()).isTrue();
        assertThat(views.get(1).lowConfidence()).isFalse();
        assertThat(views.get(2).manualCorrected()).isTrue();
        assertThat(views.get(2).lowConfidence()).isFalse();
    }

    private static LabelField field(String key, String value, String unit) {
        LabelField f = new LabelField();
        f.setFieldKey(key);
        f.setFieldValue(value);
        f.setUnit(unit);
        f.setConfidence(new BigDecimal("0.9"));
        f.setManualCorrected(0);
        f.setImagePage(0);
        if (value.matches("[0-9.]+")) {
            f.setNumericValue(new BigDecimal(value));
        }
        return f;
    }
}
