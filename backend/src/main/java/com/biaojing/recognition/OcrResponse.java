package com.biaojing.recognition;

import java.util.List;

/**
 * 一次识别调用的完整结果，对应“原始层”。
 *
 * <p>fields 非空表示该引擎直接给了结构化字段（本地模型常见）；
 * 只有 words/tables 时，由结构化层统一抽字段。两条路最终都产出同一套 StructuredField。</p>
 *
 * @param provider  引擎标识，例如 cloud:aliyun / local:http / preset
 * @param requestId 云厂商请求 ID，排查与对账用
 * @param elapsedMs 调用耗时
 * @param success   是否成功
 * @param error     失败原因（超时/429/额度耗尽/格式错误）
 * @param httpStatus HTTP 状态码，非 HTTP 引擎填 0
 * @param rawJson   云厂商完整响应；预置结果也保留一份，保证可复盘
 * @param words     文字块
 * @param tables    表格块
 * @param fields    引擎直接给出的结构化字段
 */
public record OcrResponse(String provider, String requestId, long elapsedMs, boolean success,
                          String error, int httpStatus, String rawJson, List<OcrWord> words,
                          List<OcrTable> tables, List<StructuredField> fields) {

    public boolean usable() {
        return success && ((words != null && !words.isEmpty())
                || (fields != null && !fields.isEmpty()));
    }

    public static OcrResponse failed(String provider, int httpStatus, String error, String rawJson) {
        return new OcrResponse(provider, null, 0, false, error, httpStatus, rawJson,
                List.of(), List.of(), List.of());
    }
}
