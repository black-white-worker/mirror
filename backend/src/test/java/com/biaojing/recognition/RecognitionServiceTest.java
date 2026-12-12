package com.biaojing.recognition;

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
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import javax.imageio.ImageIO;
import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assumptions.assumeTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 识别管线的编排测试：一张图进来，图片层、字段层、原始层是否都落了，
 * 坐标是否已经回到原图，质量不合格时是否真的不去调 OCR。
 */
class RecognitionServiceTest {

    private LabelMapper labelMapper;
    private LabelFieldMapper fieldMapper;
    private LabelImageMapper imageMapper;
    private OcrCallMapper callMapper;
    private MemoryStorage storage;
    private RecognitionService service;

    @BeforeEach
    void setUp() {
        labelMapper = mock(LabelMapper.class);
        fieldMapper = mock(LabelFieldMapper.class);
        imageMapper = mock(LabelImageMapper.class);
        callMapper = mock(OcrCallMapper.class);
        storage = new MemoryStorage();

        when(labelMapper.insert(any(Label.class))).thenAnswer(inv -> {
            inv.getArgument(0, Label.class).setId(11L);
            return 1;
        });
        when(imageMapper.insert(any(LabelImage.class))).thenAnswer(inv -> {
            inv.getArgument(0, LabelImage.class).setId(21L);
            return 1;
        });
        when(fieldMapper.insert(any(LabelField.class))).thenAnswer(inv -> {
            inv.getArgument(0, LabelField.class).setId(31L);
            return 1;
        });
        when(callMapper.insert(any(OcrCall.class))).thenAnswer(inv -> {
            inv.getArgument(0, OcrCall.class).setId(41L);
            return 1;
        });

        ImageProcessor processor = new ImageProcessor();
        OcrChain chain = new OcrChain(List.of(new PresetOcrClient(true)));
        service = new RecognitionService(labelMapper, fieldMapper, imageMapper, callMapper,
                storage, processor, chain, new LabelStructurer(), new OcrCache(),
                new RecognitionSettings(20 * 1024 * 1024, true),
                new JudgeSettings(0.85, "2027-03-16"), new ObjectMapper());
    }

    @Test
    @DisplayName("预置引擎：三层都落库，字段框回到原图，提示预置来源")
    void persistsThreeLayers() {
        assumeTrue(OpenCvSupport.available(), "本机 OpenCV 未加载，跳过管线测试");

        Dtos.RecognitionView view = service.recognize(SyntheticLabels.perspectivePhoto(),
                "photo.jpg", "酥皮桃酥", "糕点", "SKU-1", "靠窗自然光");

        assertThat(view.labelId()).isEqualTo(11L);
        assertThat(view.dataSource()).isEqualTo("PRESET");
        assertThat(view.degraded()).isTrue();
        assertThat(view.warning()).contains("预置结果");
        assertThat(view.image().rectified()).isTrue();
        assertThat(view.image().originalWidth()).isEqualTo(1200);
        assertThat(view.image().originalHeight()).isEqualTo(1600);
        assertThat(view.image().captureNote()).isEqualTo("靠窗自然光");

        assertThat(view.fields()).hasSizeGreaterThanOrEqualTo(10);
        for (Dtos.RecognitionFieldView f : view.fields()) {
            assertThat(f.bbox()).hasSize(4);
            assertThat(f.bboxX()).isBetween(0, 1200);
            assertThat(f.bboxY()).isBetween(0, 1600);
            assertThat(f.source()).isEqualTo("AUTO");
            assertThat(f.engine()).isEqualTo("preset");
        }

        ArgumentCaptor<LabelField> fieldCaptor = ArgumentCaptor.forClass(LabelField.class);
        verify(fieldMapper, org.mockito.Mockito.atLeast(10)).insert(fieldCaptor.capture());
        assertThat(fieldCaptor.getAllValues()).allSatisfy(f -> {
            assertThat(f.getImageId()).isEqualTo(21L);
            assertThat(f.getBboxJson()).isNotBlank();
        });

        ArgumentCaptor<OcrCall> callCaptor = ArgumentCaptor.forClass(OcrCall.class);
        verify(callMapper).insert(callCaptor.capture());
        assertThat(callCaptor.getValue().getProvider()).isEqualTo("preset");
        assertThat(callCaptor.getValue().getSuccess()).isEqualTo(1);
        assertThat(callCaptor.getValue().getRawJson()).isNotBlank();
        assertThat(callCaptor.getValue().getImageHash()).hasSize(64);

        assertThat(storage.keys).hasSize(2);
    }

    @Test
    @DisplayName("质量不合格：只落图片层，不建标签、不调 OCR")
    void qualityFailureSkipsOcr() throws Exception {
        Dtos.RecognitionView view = service.recognize(plainGray(), "gray.jpg", null, null, null, null);

        assertThat(view.labelId()).isNull();
        assertThat(view.dataSource()).isEqualTo("NONE");
        assertThat(view.qualityAdvice()).contains("模糊");
        assertThat(view.fields()).isEmpty();
        verify(labelMapper, never()).insert(any(Label.class));
        verify(callMapper, never()).insert(any(OcrCall.class));
        verify(imageMapper).insert(any(LabelImage.class));
    }

    private byte[] plainGray() throws Exception {
        BufferedImage gray = new BufferedImage(800, 1000, BufferedImage.TYPE_INT_RGB);
        Graphics2D g = gray.createGraphics();
        g.setColor(new Color(120, 120, 120));
        g.fillRect(0, 0, 800, 1000);
        g.dispose();
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        ImageIO.write(gray, "jpg", out);
        return out.toByteArray();
    }

    /** 内存存储桩：不碰磁盘，只记录 key 与字节 */
    static class MemoryStorage implements StorageService {

        final Map<String, byte[]> files = new LinkedHashMap<>();
        final List<String> keys = new java.util.ArrayList<>();

        @Override
        public String put(byte[] data, String filename, String contentType) {
            String key = "202612/" + keys.size() + "-" + filename;
            files.put(key, data);
            keys.add(key);
            return key;
        }

        @Override
        public InputStream get(String key) {
            return new ByteArrayInputStream(files.get(key));
        }

        @Override
        public boolean exists(String key) {
            return files.containsKey(key);
        }

        @Override
        public String publicUrl(String key) {
            return "/api/files/" + key;
        }

        @Override
        public String type() {
            return "memory";
        }
    }
}
