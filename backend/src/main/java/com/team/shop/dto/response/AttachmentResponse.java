package com.team.shop.dto.response;

import com.team.shop.entity.AfterSaleAttachment;

public record AttachmentResponse(String attachmentId, String url, String originalName) {
    public static AttachmentResponse from(AfterSaleAttachment attachment) {
        return new AttachmentResponse(
                attachment.getId().toString(),
                "/api/after-sale-attachments/" + attachment.getId() + "/content",
                attachment.getOriginalName());
    }
}
