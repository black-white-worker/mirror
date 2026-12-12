package com.biaojing.storage;

import com.biaojing.common.BizException;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * 本地存储的回归测试。
 * 图片是证据链的根：存不进去、取不出来、或让人用 ../ 跳出目录，都会让报告失去依据。
 */
class LocalStorageServiceTest {

    @TempDir
    Path tempDir;

    @Test
    @DisplayName("put/get/exists 闭环：key 按年月分目录，扩展名统一小写")
    void putAndGetRoundTrip() throws Exception {
        LocalStorageService storage = new LocalStorageService(tempDir.toString());

        String key = storage.put("证据图片".getBytes(StandardCharsets.UTF_8), "Label.JPG", "image/jpeg");

        assertThat(key).startsWith(LocalDate.now().format(DateTimeFormatter.ofPattern("yyyyMM")) + "/");
        assertThat(key).endsWith(".jpg");
        assertThat(storage.exists(key)).isTrue();
        assertThat(storage.publicUrl(key)).isEqualTo("/api/files/" + key);

        try (InputStream in = storage.get(key)) {
            assertThat(new String(in.readAllBytes(), StandardCharsets.UTF_8)).isEqualTo("证据图片");
        }
        assertThat(storage.type()).isEqualTo("local");
    }

    @Test
    @DisplayName("文件名没有扩展名时也能存，key 不带点号后缀")
    void filenameWithoutExtension() {
        LocalStorageService storage = new LocalStorageService(tempDir.toString());
        String key = storage.put(new byte[]{1}, "label", null);
        assertThat(key).doesNotContain(".");
        assertThat(storage.exists(key)).isTrue();
    }

    @Test
    @DisplayName("get 不存在的 key：抛 404 语义异常，而不是返回 null")
    void missingFileThrows() {
        LocalStorageService storage = new LocalStorageService(tempDir.toString());
        assertThatThrownBy(() -> storage.get("202612/nope.jpg"))
                .isInstanceOf(BizException.class).hasMessageContaining("文件不存在");
    }

    @Test
    @DisplayName("路径穿越必须拦住：../ 不能跳出存储根目录")
    void pathTraversalRejected() {
        LocalStorageService storage = new LocalStorageService(tempDir.toString());
        assertThatThrownBy(() -> storage.get("../secret.txt"))
                .isInstanceOf(BizException.class).hasMessageContaining("非法");
        // exists 同样不得把非法路径当成"不存在"静默放过，否则调用方会以为只是文件没上传
        assertThatThrownBy(() -> storage.exists("../secret.txt"))
                .isInstanceOf(BizException.class).hasMessageContaining("非法");
    }
}
