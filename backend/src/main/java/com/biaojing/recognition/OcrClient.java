package com.biaojing.recognition;

/**
 * 可替换的识别引擎。云、本地、预置都实现这一个接口，
 * 上层 RecognitionService 只认 OcrResponse，换引擎不动业务代码。
 */
public interface OcrClient {

    /** 引擎标识，会原样写进字段的 engine 列与原始层 */
    String name();

    /** 是否启用。关闭的引擎不参与降级链，避免“以为在调云其实调的是预置” */
    boolean enabled();

    /**
     * 识别一张已压缩的图片。
     *
     * @param image    送 OCR 的 JPEG 字节
     * @param filename 原始文件名，部分云厂商用于判断方向
     * @param width    图片宽
     * @param height   图片高
     */
    OcrResponse recognize(byte[] image, String filename, int width, int height);
}
