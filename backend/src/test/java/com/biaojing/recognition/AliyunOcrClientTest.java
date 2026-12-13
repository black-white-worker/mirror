package com.biaojing.recognition;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 阿里云返回结构映射测试：不发网络请求，只验证 Data → OcrResponse 的字段转换。
 * 重点盯 prob(0-100→0-1) 和 pos 四点坐标，坐标错了证据框就会画偏。
 */
class AliyunOcrClientTest {

    @Test
    void mapsPrismWordsAndNormalizesConfidence() {
        String data = """
                {
                  "content": "净含量：200g",
                  "prism_wnum": 1,
                  "prism_wordsInfo": [{
                    "word": "净含量：200g",
                    "prob": 99,
                    "pos": [
                      {"x": 120, "y": 640},
                      {"x": 420, "y": 640},
                      {"x": 420, "y": 688},
                      {"x": 120, "y": 688}
                    ]
                  }]
                }
                """;

        OcrResponse response = AliyunOcrClient.parseData("req-1", data, 12, 200);

        assertTrue(response.usable());
        assertEquals("cloud:aliyun", response.provider());
        assertEquals("req-1", response.requestId());
        assertEquals(1, response.words().size());
        OcrWord word = response.words().get(0);
        assertEquals("净含量：200g", word.text());
        assertEquals(0.99, word.confidence(), 1e-6);
        assertEquals(4, word.polygon().size());
        assertEquals(120, word.polygon().get(0).x(), 1e-6);
        assertEquals(688, word.polygon().get(2).y(), 1e-6);
    }

    @Test
    void fallsBackToAxisAlignedBoxWhenPosMissing() {
        String data = """
                {"prism_wordsInfo":[{
                  "word":"生产日期 2026-12-13",
                  "prob":87,
                  "x":10,"y":20,"width":300,"height":40
                }]}
                """;

        OcrResponse response = AliyunOcrClient.parseData("req-2", data, 8, 200);

        assertTrue(response.usable());
        OcrWord word = response.words().get(0);
        assertEquals(0.87, word.confidence(), 1e-6);
        assertEquals(310, word.polygon().get(1).x(), 1e-6);
        assertEquals(60, word.polygon().get(2).y(), 1e-6);
    }

    @Test
    void rejectsResponseWithoutUsableCoordinates() {
        String data = """
                {"prism_wordsInfo":[{"word":"只有文字没有坐标","prob":90}]}
                """;

        OcrResponse response = AliyunOcrClient.parseData("req-3", data, 8, 200);

        assertFalse(response.success());
        assertTrue(response.words().isEmpty());
        assertTrue(response.error().contains("未返回可用文字块"));
    }
}
