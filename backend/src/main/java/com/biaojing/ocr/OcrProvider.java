package com.biaojing.ocr;

import java.util.List;

/**
 * OCR 抽象。实现可替换（stub / 本地模型 / 独立服务），
 * 上层只依赖这个接口，因此“关掉 AI 手动录入仍能走完流程”是天然成立的。
 */
public interface OcrProvider {

    /** 实现标识，返回给前端展示，避免把预置结果当成实时识别 */
    String providerName();

    List<OcrResult.OcrField> recognize(byte[] image, String filename);
}
