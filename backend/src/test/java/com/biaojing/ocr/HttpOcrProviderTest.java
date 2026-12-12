package com.biaojing.ocr;

import com.biaojing.common.BizException;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.core.env.Environment;

import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * 远端 OCR 客户端的协议回归测试。
 * 用 JDK 自带 HttpServer 起一个假服务，不碰外网：
 * 测的是"约定字段能解析、坏响应能降级为人工录入"，而不是识别率。
 */
class HttpOcrProviderTest {

    private HttpServer server;
    private String endpoint;
    private final AtomicReference<String> lastBody = new AtomicReference<>();
    private volatile int status = 200;
    private volatile String responseBody = "{\"fields\":[]}";

    @BeforeEach
    void startFakeService() throws IOException {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/recognize", this::handle);
        server.start();
        endpoint = "http://127.0.0.1:" + server.getAddress().getPort();
    }

    @AfterEach
    void stop() {
        server.stop(0);
    }

    private void handle(HttpExchange exchange) throws IOException {
        lastBody.set(new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
        byte[] out = responseBody.getBytes(StandardCharsets.UTF_8);
        exchange.getResponseHeaders().add("Content-Type", "application/json");
        exchange.sendResponseHeaders(status, out.length);
        try (OutputStream os = exchange.getResponseBody()) {
            os.write(out);
        }
    }

    private HttpOcrProvider provider() {
        Environment env = mock(Environment.class);
        when(env.getProperty("app.ocr.endpoint", "http://localhost:8866")).thenReturn(endpoint);
        when(env.getProperty("app.ocr.timeout-ms", "20000")).thenReturn("3000");
        return new HttpOcrProvider(env);
    }

    @Test
    @DisplayName("标准响应：fields + bbox 对象 + confidence 全部解析，请求体带 base64")
    void parseStandardResponse() {
        responseBody = """
                {"fields":[
                  {"fieldKey":"energy","fieldLabel":"能量","fieldValue":"2100","unit":"kJ",
                   "confidence":0.93,"bbox":{"x":120,"y":640,"w":300,"h":48}},
                  {"fieldKey":"sodium","fieldValue":"320","unit":"mg","confidence":0.88,
                   "bboxX":10,"bboxY":20,"bboxW":30,"bboxH":40}
                ]}
                """;

        List<OcrResult.OcrField> fields = provider().recognize("img".getBytes(), "a.jpg");

        assertThat(fields).hasSize(2);
        OcrResult.OcrField energy = fields.get(0);
        assertThat(energy.fieldKey()).isEqualTo("energy");
        assertThat(energy.fieldLabel()).isEqualTo("能量");
        assertThat(energy.confidence()).isEqualTo(0.93);
        assertThat(energy.bboxX()).isEqualTo(120);
        assertThat(energy.bboxW()).isEqualTo(300);

        OcrResult.OcrField sodium = fields.get(1);
        assertThat(sodium.bboxY()).isEqualTo(20);
        assertThat(sodium.fieldLabel()).as("缺 fieldLabel 时回落到 key").isEqualTo("sodium");

        assertThat(lastBody.get()).contains("\"image\"").contains("\"filename\":\"a.jpg\"");
    }

    @Test
    @DisplayName("裸数组响应也认，方便换云厂商实现")
    void parseArrayResponse() {
        responseBody = "[{\"fieldKey\":\"sugar\",\"fieldValue\":\"2.1\",\"confidence\":0.7}]";

        List<OcrResult.OcrField> fields = provider().recognize("img".getBytes(), "a.jpg");

        assertThat(fields).hasSize(1);
        assertThat(fields.get(0).fieldKey()).isEqualTo("sugar");
        assertThat(fields.get(0).bboxX()).isNull();
    }

    @Test
    @DisplayName("服务 500：抛 502 语义的错误，上层降级为手动录入")
    void non200Throws() {
        status = 500;
        responseBody = "boom";

        assertThatThrownBy(() -> provider().recognize("img".getBytes(), "a.jpg"))
                .isInstanceOf(BizException.class)
                .hasMessageContaining("OCR 服务返回 500");
    }

    @Test
    @DisplayName("返回空 fields 或缺 key：明确报错，不把空结果当识别成功")
    void emptyFieldsThrows() {
        responseBody = "{\"fields\":[]}";
        assertThatThrownBy(() -> provider().recognize("img".getBytes(), "a.jpg"))
                .isInstanceOf(BizException.class).hasMessageContaining("没有返回可用字段");

        responseBody = "{\"fields\":[{\"fieldValue\":\"只有值没有键\"}]}";
        assertThatThrownBy(() -> provider().recognize("img".getBytes(), "a.jpg"))
                .isInstanceOf(BizException.class).hasMessageContaining("缺少 fieldKey");
    }

    @Test
    @DisplayName("providerName 带出真实 endpoint，前端据此区分 stub 与真服务")
    void providerNameExposesEndpoint() {
        assertThat(provider().providerName()).isEqualTo("http:" + endpoint);
    }
}
