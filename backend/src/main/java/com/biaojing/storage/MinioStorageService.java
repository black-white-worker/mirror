package com.biaojing.storage;

import com.biaojing.common.BizException;
import io.minio.BucketExistsArgs;
import io.minio.GetObjectArgs;
import io.minio.GetPresignedObjectUrlArgs;
import io.minio.MakeBucketArgs;
import io.minio.MinioClient;
import io.minio.PutObjectArgs;
import io.minio.StatObjectArgs;
import io.minio.http.Method;
import jakarta.annotation.PostConstruct;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Service;

import java.io.ByteArrayInputStream;
import java.io.InputStream;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.UUID;
import java.util.concurrent.TimeUnit;

/**
 * MinIO 存储。上线切 app.storage.type=minio 并填 endpoint / ak / sk 即可，
 * 业务代码不变。桶不存在时自动创建，避免部署时手工初始化。
 */
@Slf4j
@Service
@ConditionalOnProperty(name = "app.storage.type", havingValue = "minio")
public class MinioStorageService implements StorageService {

    private static final DateTimeFormatter MONTH = DateTimeFormatter.ofPattern("yyyyMM");

    private final String endpoint;
    private final String accessKey;
    private final String secretKey;
    private final String bucket;
    private MinioClient client;

    public MinioStorageService(@Value("${app.storage.minio.endpoint:}") String endpoint,
                               @Value("${app.storage.minio.access-key:}") String accessKey,
                               @Value("${app.storage.minio.secret-key:}") String secretKey,
                               @Value("${app.storage.minio.bucket:biaojing}") String bucket) {
        this.endpoint = endpoint;
        this.accessKey = accessKey;
        this.secretKey = secretKey;
        this.bucket = bucket;
    }

    @PostConstruct
    void init() {
        if (endpoint == null || endpoint.isBlank()) {
            log.warn("app.storage.type=minio 但未配置 endpoint，文件写入会失败");
            return;
        }
        this.client = MinioClient.builder()
                .endpoint(endpoint)
                .credentials(accessKey, secretKey)
                .build();
        try {
            boolean exists = client.bucketExists(BucketExistsArgs.builder().bucket(bucket).build());
            if (!exists) {
                client.makeBucket(MakeBucketArgs.builder().bucket(bucket).build());
                log.info("已创建 MinIO 桶: {}", bucket);
            }
        } catch (Exception e) {
            log.warn("MinIO 初始化失败: {}", e.getMessage());
        }
    }

    @Override
    public String put(byte[] data, String filename, String contentType) {
        requireClient();
        String ext = extensionOf(filename);
        String key = LocalDate.now().format(MONTH) + "/" + UUID.randomUUID().toString().replace("-", "") + ext;
        try (ByteArrayInputStream in = new ByteArrayInputStream(data)) {
            client.putObject(PutObjectArgs.builder()
                    .bucket(bucket)
                    .object(key)
                    .stream(in, data.length, -1)
                    .contentType(contentType == null ? "application/octet-stream" : contentType)
                    .build());
            return key;
        } catch (Exception e) {
            throw new BizException(500, "上传到 MinIO 失败: " + e.getMessage());
        }
    }

    @Override
    public InputStream get(String key) {
        requireClient();
        try {
            return client.getObject(GetObjectArgs.builder().bucket(bucket).object(key).build());
        } catch (Exception e) {
            throw new BizException(404, "对象不存在: " + key);
        }
    }

    @Override
    public boolean exists(String key) {
        requireClient();
        try {
            client.statObject(StatObjectArgs.builder().bucket(bucket).object(key).build());
            return true;
        } catch (Exception e) {
            return false;
        }
    }

    @Override
    public String publicUrl(String key) {
        requireClient();
        try {
            return client.getPresignedObjectUrl(GetPresignedObjectUrlArgs.builder()
                    .method(Method.GET)
                    .bucket(bucket)
                    .object(key)
                    .expiry(7, TimeUnit.DAYS)
                    .build());
        } catch (Exception e) {
            throw new BizException(500, "生成预签名地址失败: " + e.getMessage());
        }
    }

    @Override
    public String type() {
        return "minio";
    }

    private void requireClient() {
        if (client == null) {
            throw new BizException(500, "MinIO 未配置，请检查 MINIO_ENDPOINT / AK / SK");
        }
    }

    private String extensionOf(String filename) {
        if (filename == null) {
            return "";
        }
        int dot = filename.lastIndexOf('.');
        if (dot < 0 || dot == filename.length() - 1) {
            return "";
        }
        String ext = filename.substring(dot).toLowerCase();
        return ext.matches("\\.[a-z0-9]{1,8}") ? ext : "";
    }
}
