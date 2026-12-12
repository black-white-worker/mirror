package com.biaojing.storage;

import java.io.InputStream;

/**
 * 存储抽象。图片与导出件一律走这里，业务代码不出现任何本地绝对路径，
 * 本地开发用 local，上线切 minio 只改配置。
 */
public interface StorageService {

    /** 存入并返回 key（相对路径或对象名），不返回 URL */
    String put(byte[] data, String filename, String contentType);

    InputStream get(String key);

    boolean exists(String key);

    /** 对外可访问地址：local 返回 /api/files/{key}，minio 返回预签名地址 */
    String publicUrl(String key);

    String type();
}
