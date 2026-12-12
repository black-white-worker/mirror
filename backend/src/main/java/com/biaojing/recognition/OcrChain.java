package com.biaojing.recognition;

import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/**
 * 识别降级链：云 → 本地 → 预置 → 人工。
 *
 * <p>每一步都记录 attempts，最终落进原始层。页面上的“当前数据来源”
 * 直接取 outcome.dataSource，禁止把预置结果伪装成实时识别。</p>
 */
@Component
public class OcrChain {

    private final List<OcrClient> clients;

    public OcrChain(List<OcrClient> clients) {
        // 顺序固定，避免 Spring 注入顺序变化导致“有时用预置、有时用云”
        this.clients = clients.stream()
                .sorted(Comparator.comparingInt(c -> rank(c.name())))
                .toList();
    }

    /** 当前启用的识别来源，供 /meta 明示，避免页面猜 */
    public List<String> enabledSources() {
        return clients.stream().filter(OcrClient::enabled).map(OcrClient::name).toList();
    }

    public OcrOutcome recognize(byte[] image, String filename, int width, int height) {
        List<OcrResponse> attempts = new ArrayList<>();
        List<String> failures = new ArrayList<>();
        for (OcrClient client : clients) {
            if (!client.enabled()) {
                continue;
            }
            OcrResponse response = client.recognize(image, filename, width, height);
            attempts.add(response);
            if (response.usable()) {
                boolean degraded = !client.name().startsWith("cloud");
                return new OcrOutcome(response, sourceOf(client.name()), degraded,
                        degraded ? "云识别不可用，已降级为 " + client.name() : null, attempts);
            }
            failures.add(client.name() + ": " + (response.error() == null ? "无可用结果" : response.error()));
        }
        String reason = failures.isEmpty() ? "没有启用的识别引擎" : String.join("；", failures);
        return new OcrOutcome(OcrResponse.failed("none", 0, reason, null), "NONE",
                true, reason, attempts);
    }

    private static int rank(String name) {
        if (name.startsWith("cloud")) {
            return 0;
        }
        if (name.startsWith("local")) {
            return 1;
        }
        if (name.startsWith("preset")) {
            return 2;
        }
        return 3;
    }

    private static String sourceOf(String name) {
        if (name.startsWith("cloud")) {
            return "CLOUD";
        }
        if (name.startsWith("local")) {
            return "LOCAL";
        }
        if (name.startsWith("preset")) {
            return "PRESET";
        }
        return "MANUAL";
    }

    /**
     * @param response     最终采用的结果
     * @param dataSource   CLOUD / LOCAL / PRESET / NONE
     * @param degraded     是否发生降级
     * @param degradeReason 降级原因
     * @param attempts     所有尝试，按顺序落原始层
     */
    public record OcrOutcome(OcrResponse response, String dataSource, boolean degraded,
                             String degradeReason, List<OcrResponse> attempts) {
    }
}
