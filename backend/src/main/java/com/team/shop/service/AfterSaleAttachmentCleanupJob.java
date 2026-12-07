package com.team.shop.service;

import com.team.shop.repository.AfterSaleAttachmentRepository;
import com.team.shop.domain.BusinessTime;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.domain.PageRequest;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;

import java.io.IOException;
import java.time.Duration;
import java.time.LocalDateTime;

@Component
public class AfterSaleAttachmentCleanupJob {
    private static final Logger log = LoggerFactory.getLogger(AfterSaleAttachmentCleanupJob.class);

    private final AfterSaleAttachmentRepository attachments;
    private final AfterSaleAttachmentStorage storage;
    private final TransactionTemplate transactions;
    private final Duration orphanRetention;

    public AfterSaleAttachmentCleanupJob(
            AfterSaleAttachmentRepository attachments,
            AfterSaleAttachmentStorage storage,
            TransactionTemplate transactions,
            @Value("${shop.after-sale.orphan-retention:PT24H}") Duration orphanRetention) {
        if (orphanRetention.isNegative()) {
            throw new IllegalArgumentException("after-sale orphan retention cannot be negative");
        }
        this.attachments = attachments;
        this.storage = storage;
        this.transactions = transactions;
        this.orphanRetention = orphanRetention;
    }

    @Scheduled(
            initialDelayString = "${shop.after-sale.cleanup.initial-delay-ms:3600000}",
            fixedDelayString = "${shop.after-sale.cleanup.delay-ms:3600000}")
    public void cleanOrphans() {
        LocalDateTime cutoff = BusinessTime.now().minus(orphanRetention);
        for (Long id : attachments.findOrphanIdsUploadedBefore(cutoff, PageRequest.of(0, 100))) {
            try {
                transactions.executeWithoutResult(status -> cleanOne(id, cutoff));
            } catch (RuntimeException e) {
                log.error("Failed to clean orphan after-sale attachment {}", id, e);
            }
        }
    }

    private void cleanOne(Long id, LocalDateTime cutoff) {
        var attachment = attachments.findByIdForUpdate(id).orElse(null);
        if (attachment == null || attachment.isBound() || !attachment.getUploadedAt().isBefore(cutoff)) {
            return;
        }
        try {
            storage.deleteStored(attachment.getStorageKey());
        } catch (IOException e) {
            throw new IllegalStateException("Unable to remove orphan attachment file " + id, e);
        }
        attachments.delete(attachment);
        attachments.flush();
    }
}
