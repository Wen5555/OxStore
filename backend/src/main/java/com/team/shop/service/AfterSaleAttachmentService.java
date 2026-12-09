package com.team.shop.service;

import com.team.shop.dto.response.AttachmentResponse;
import com.team.shop.domain.BusinessTime;
import com.team.shop.entity.AfterSaleAttachment;
import com.team.shop.exception.ApiBusinessException;
import com.team.shop.exception.NotFoundException;
import com.team.shop.repository.AfterSaleAttachmentRepository;
import com.team.shop.repository.CustomerRepository;
import com.team.shop.security.CustomerAccess;
import com.team.shop.security.UserIdentity;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.nio.file.Path;
import java.time.LocalDateTime;

@Service
public class AfterSaleAttachmentService {
    private static final Logger log = LoggerFactory.getLogger(AfterSaleAttachmentService.class);

    private final CustomerAccess access;
    private final CustomerRepository customers;
    private final AfterSaleAttachmentRepository attachments;
    private final AfterSaleAttachmentStorage storage;

    public AfterSaleAttachmentService(
            CustomerAccess access,
            CustomerRepository customers,
            AfterSaleAttachmentRepository attachments,
            AfterSaleAttachmentStorage storage) {
        this.access = access;
        this.customers = customers;
        this.attachments = attachments;
        this.storage = storage;
    }

    @Transactional
    public AttachmentResponse upload(MultipartFile file) {
        Long customerId = access.requireCustomerId();
        String storageKey = storage.store(file);
        try {
            var customer = customers.findById(customerId)
                    .orElseThrow(() -> new NotFoundException("顾客不存在"));
            AfterSaleAttachment attachment = attachments.saveAndFlush(new AfterSaleAttachment(
                    customer,
                    storageKey,
                    safeOriginalName(file.getOriginalFilename()),
                    file.getContentType(),
                    file.getSize(),
                    BusinessTime.now()));
            registerRollbackCleanup(storageKey);
            return AttachmentResponse.from(attachment);
        } catch (RuntimeException e) {
            deleteAfterFailure(storageKey, e);
            throw e;
        }
    }

    @Transactional(readOnly = true)
    public StoredAttachment open(Long attachmentId, UserIdentity identity) {
        AfterSaleAttachment attachment = attachments.findByIdWithApplication(attachmentId)
                .orElseThrow(() -> new NotFoundException("附件不存在", 40406));
        authorize(attachment, identity);
        Path path = storage.resolve(attachment.getStorageKey());
        return new StoredAttachment(path, safeOriginalName(attachment.getOriginalName()));
    }

    private void authorize(AfterSaleAttachment attachment, UserIdentity identity) {
        if (identity == null) {
            access.requireCustomerId();
            return;
        }
        if ("CUSTOMER".equals(identity.role())) {
            if (!attachment.getUploader().getId().equals(identity.userId())) {
                throw new ApiBusinessException(403, 40302, "无权操作", null);
            }
            return;
        }
        if ("SELLER".equals(identity.role()) && attachment.getApplication() != null) {
            return;
        }
        throw new ApiBusinessException(403, 40302, "无权操作", null);
    }

    private void registerRollbackCleanup(String storageKey) {
        TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
            @Override
            public void afterCompletion(int status) {
                if (status != STATUS_COMMITTED) {
                    try {
                        storage.deleteStored(storageKey);
                    } catch (IOException e) {
                        log.error("Failed to remove rolled-back after-sale attachment {}", storageKey, e);
                    }
                }
            }
        });
    }

    private void deleteAfterFailure(String storageKey, RuntimeException original) {
        try {
            storage.deleteStored(storageKey);
        } catch (IOException cleanupFailure) {
            original.addSuppressed(cleanupFailure);
        }
    }

    private static String safeOriginalName(String originalName) {
        if (originalName == null || originalName.isBlank()) {
            return "attachment";
        }
        String basename = originalName.replace('\\', '/');
        basename = basename.substring(basename.lastIndexOf('/') + 1);
        String safe = basename.replaceAll("[\\p{Cntrl}]", "").trim();
        return safe.isEmpty() ? "attachment" : safe;
    }

    public record StoredAttachment(Path path, String originalName) {
    }
}
