package com.biaojing.recognition;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/**
 * 识别管线的可调参数集中在这里，避免散落在各服务的 @Value 里。
 */
@Component
public class RecognitionSettings {

    private final long maxBytes;
    private final boolean cacheEnabled;

    public RecognitionSettings(@Value("${app.recognition.max-bytes:20971520}") long maxBytes,
                               @Value("${app.recognition.cache-enabled:true}") boolean cacheEnabled) {
        this.maxBytes = maxBytes;
        this.cacheEnabled = cacheEnabled;
    }

    public long maxBytes() {
        return maxBytes;
    }

    public boolean cacheEnabled() {
        return cacheEnabled;
    }
}
