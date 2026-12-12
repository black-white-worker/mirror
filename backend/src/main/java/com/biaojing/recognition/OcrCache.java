package com.biaojing.recognition;

import org.springframework.stereotype.Component;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 识别结果缓存：同一张图重复上传不重复烧云额度。
 * 本地用有界 LRU（最多 64 张）；上服务器后替换为 Redis 即可，接口不变。
 */
@Component
public class OcrCache {

    private static final int MAX = 64;

    private final Map<String, OcrChain.OcrOutcome> cache = new LinkedHashMap<>(16, 0.75f, true) {
        @Override
        protected boolean removeEldestEntry(Map.Entry<String, OcrChain.OcrOutcome> eldest) {
            return size() > MAX;
        }
    };

    public synchronized OcrChain.OcrOutcome get(String hash) {
        return cache.get(hash);
    }

    public synchronized void put(String hash, OcrChain.OcrOutcome outcome) {
        cache.put(hash, outcome);
    }
}
