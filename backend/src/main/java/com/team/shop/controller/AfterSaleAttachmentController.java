package com.team.shop.controller;

import com.team.shop.dto.ApiResponse;
import com.team.shop.dto.response.AttachmentResponse;
import com.team.shop.service.AfterSaleAttachmentService;
import com.team.shop.security.UserIdentity;
import org.springframework.core.io.FileSystemResource;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.http.HttpStatus;
import org.springframework.web.multipart.MultipartFile;

import java.nio.charset.StandardCharsets;

@RestController
public class AfterSaleAttachmentController {
    private final AfterSaleAttachmentService attachments;

    public AfterSaleAttachmentController(AfterSaleAttachmentService attachments) {
        this.attachments = attachments;
    }

    @PostMapping("/api/me/after-sale-attachments")
    @ResponseStatus(HttpStatus.CREATED)
    public ApiResponse<AttachmentResponse> upload(@RequestParam("file") MultipartFile file) {
        return ApiResponse.ok(attachments.upload(file));
    }

    @GetMapping("/api/after-sale-attachments/{attachmentId}/content")
    public ResponseEntity<FileSystemResource> content(
            @PathVariable Long attachmentId,
            @AuthenticationPrincipal UserIdentity identity) {
        var file = attachments.open(attachmentId, identity);
        return ResponseEntity.ok()
                .contentType(MediaType.APPLICATION_OCTET_STREAM)
                .header(HttpHeaders.CONTENT_DISPOSITION,
                        ContentDisposition.attachment()
                                .filename(file.originalName(), StandardCharsets.UTF_8)
                                .build()
                                .toString())
                .header("X-Content-Type-Options", "nosniff")
                .body(new FileSystemResource(file.path()));
    }
}
