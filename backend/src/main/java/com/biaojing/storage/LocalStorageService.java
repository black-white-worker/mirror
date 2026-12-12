package com.biaojing.storage;

import com.biaojing.common.BizException;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Service;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.StandardOpenOption;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.UUID;

/**
 * 本地存储：写入 ${STORAGE_LOCAL_PATH}/{yyyyMM}/{uuid}.{ext}。
 * 只用于开发与单机演示，生产切 MinIO；路径通过配置注入，不写死在代码里。
 */
@Service
@ConditionalOnProperty(name = "app.storage.type", havingValue = "local", matchIfMissing = true)
public class LocalStorageService implements StorageService {

    private static final DateTimeFormatter MONTH = DateTimeFormatter.ofPattern("yyyyMM");

    private final Path root;

    public LocalStorageService(@Value("${app.storage.local-path:./data/upload}") String localPath) {
        this.root = Paths.get(localPath).toAbsolutePath().normalize();
        try {
            Files.createDirectories(this.root);
        } catch (IOException e) {
            throw new IllegalStateException("无法创建本地存储目录: " + this.root, e);
        }
    }

    @Override
    public String put(byte[] data, String filename, String contentType) {
        String ext = extensionOf(filename);
        String key = LocalDate.now().format(MONTH) + "/" + UUID.randomUUID().toString().replace("-", "") + ext;
        Path target = resolve(key);
        try {
            Files.createDirectories(target.getParent());
            Files.write(target, data, StandardOpenOption.CREATE_NEW);
            return key;
        } catch (IOException e) {
            throw new BizException(500, "写入文件失败: " + e.getMessage());
        }
    }

    @Override
    public InputStream get(String key) {
        try {
            return Files.newInputStream(resolve(key));
        } catch (IOException e) {
            throw new BizException(404, "文件不存在: " + key);
        }
    }

    @Override
    public boolean exists(String key) {
        return Files.exists(resolve(key));
    }

    @Override
    public String publicUrl(String key) {
        return "/api/files/" + key;
    }

    @Override
    public String type() {
        return "local";
    }

    private Path resolve(String key) {
        Path p = root.resolve(key).normalize();
        if (!p.startsWith(root)) {
            throw new BizException(400, "非法的文件路径");
        }
        return p;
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
