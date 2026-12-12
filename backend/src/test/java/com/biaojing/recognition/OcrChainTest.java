package com.biaojing.recognition;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 降级链的回归测试：云失败必须落到本地/预置，且 dataSource 如实标注。
 * 不允许“调的是预置，页面上写云识别”。
 */
class OcrChainTest {

    @Test
    @DisplayName("云失败 → 本地失败 → 预置成功：最终标记 PRESET 且 degraded")
    void fallsThroughToPreset() {
        OcrChain chain = new OcrChain(List.of(
                new StubClient("cloud", true, false),
                new StubClient("local:http", true, false),
                new StubClient("preset", true, true)));

        OcrChain.OcrOutcome outcome = chain.recognize(new byte[]{1}, "a.jpg", 100, 100);

        assertThat(outcome.dataSource()).isEqualTo("PRESET");
        assertThat(outcome.degraded()).isTrue();
        assertThat(outcome.response().provider()).isEqualTo("preset");
        assertThat(outcome.attempts()).hasSize(3);
    }

    @Test
    @DisplayName("云成功：直接用云，不触发降级")
    void cloudFirst() {
        OcrChain chain = new OcrChain(List.of(
                new StubClient("preset", true, true),
                new StubClient("cloud", true, true)));

        OcrChain.OcrOutcome outcome = chain.recognize(new byte[]{1}, "a.jpg", 100, 100);

        assertThat(outcome.dataSource()).isEqualTo("CLOUD");
        assertThat(outcome.degraded()).isFalse();
        assertThat(outcome.attempts()).hasSize(1);
    }

    @Test
    @DisplayName("全部关闭：返回 NONE，不伪造成功")
    void noneEnabled() {
        OcrChain chain = new OcrChain(List.of(new StubClient("preset", false, true)));

        OcrChain.OcrOutcome outcome = chain.recognize(new byte[]{1}, "a.jpg", 100, 100);

        assertThat(outcome.dataSource()).isEqualTo("NONE");
        assertThat(outcome.response().success()).isFalse();
        assertThat(outcome.degradeReason()).contains("没有启用的识别引擎");
    }

    private record StubClient(String name, boolean enabled, boolean success) implements OcrClient {

        @Override
        public OcrResponse recognize(byte[] image, String filename, int width, int height) {
            if (!success) {
                return OcrResponse.failed(name, 503, "stub failure", null);
            }
            return new OcrResponse(name, "req-1", 1, true, null, 200, "{}",
                    List.of(new OcrWord("净含量：200g", 0.9, List.of(
                            new ImageTransform.Point(0, 0), new ImageTransform.Point(10, 0),
                            new ImageTransform.Point(10, 10), new ImageTransform.Point(0, 10)))),
                    List.of(), List.of());
        }
    }
}
