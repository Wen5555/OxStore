package com.team.shop.service;

import com.team.shop.exception.ApiBusinessException;
import com.team.shop.exception.NotFoundException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.UUID;

@Service
public class AfterSaleAttachmentStorage {
    private static final Logger log = LoggerFactory.getLogger(AfterSaleAttachmentStorage.class);
    private final Path storageDirectory;

    public AfterSaleAttachmentStorage(@Value("${shop.upload-dir}") String uploadDirectory) {
        this.storageDirectory = Path.of(uploadDirectory).toAbsolutePath().normalize().resolve("after-sale");
    }

    public String store(MultipartFile file) {
        if (file == null || file.isEmpty()) {
            throw new ApiBusinessException(400, 40001, "请上传售后附件", null);
        }

        String storageKey = UUID.randomUUID().toString();
        try {
            Files.createDirectories(storageDirectory);
            try (InputStream input = file.getInputStream()) {
                Files.copy(input, pathFor(storageKey), StandardCopyOption.REPLACE_EXISTING);
            }
            return storageKey;
        } catch (IOException e) {
            try {
                Files.deleteIfExists(pathFor(storageKey));
            } catch (IOException cleanupFailure) {
                e.addSuppressed(cleanupFailure);
            }
            log.error("Failed to store after-sale attachment {}", storageKey, e);
            throw new ApiBusinessException(500, 50000, "附件保存失败，请重试", null);
        }
    }

    public Path resolve(String storageKey) {
        Path path = pathFor(storageKey);
        if (!path.startsWith(storageDirectory) || !Files.isRegularFile(path)) {
            throw new NotFoundException("附件不存在", 40406);
        }
        return path;
    }

    public void deleteStored(String storageKey) throws IOException {
        Files.deleteIfExists(pathFor(storageKey));
    }

    private Path pathFor(String storageKey) {
        Path path = storageDirectory.resolve(storageKey).normalize();
        if (!path.startsWith(storageDirectory)) {
            throw new IllegalArgumentException("Invalid attachment storage key");
        }
        return path;
    }
}
