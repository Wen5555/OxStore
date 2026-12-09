package com.team.shop.service;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.team.shop.domain.AfterSaleStatus;
import com.team.shop.domain.OrderStatus;
import com.team.shop.domain.ReceiptOperationType;
import com.team.shop.dto.request.ChallengeBRequestParser;
import com.team.shop.dto.response.AfterSaleResponse;
import com.team.shop.entity.AfterSaleApplication;
import com.team.shop.entity.OperationReceipt;
import com.team.shop.entity.OrderItem;
import com.team.shop.exception.ApiBusinessException;
import com.team.shop.exception.NotFoundException;
import com.team.shop.repository.AfterSaleApplicationRepository;
import com.team.shop.repository.AfterSaleAttachmentRepository;
import com.team.shop.repository.OperationReceiptRepository;
import com.team.shop.repository.OrderItemRepository;
import com.team.shop.repository.ShopOrderRepository;
import com.team.shop.security.CustomerAccess;
import org.springframework.stereotype.Service;

import java.math.BigInteger;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.LinkedHashSet;
import java.util.List;

@Service
public class AfterSaleService {
    private final ChallengeCTransactions transactions;
    private final CustomerAccess access;
    private final ShopOrderRepository orders;
    private final OrderItemRepository orderItems;
    private final AfterSaleApplicationRepository applications;
    private final AfterSaleAttachmentRepository attachments;
    private final OperationReceiptRepository receipts;
    private final ObjectMapper json;

    public AfterSaleService(
            ChallengeCTransactions transactions,
            CustomerAccess access,
            ShopOrderRepository orders,
            OrderItemRepository orderItems,
            AfterSaleApplicationRepository applications,
            AfterSaleAttachmentRepository attachments,
            OperationReceiptRepository receipts,
            ObjectMapper json) {
        this.transactions = transactions;
        this.access = access;
        this.orders = orders;
        this.orderItems = orderItems;
        this.applications = applications;
        this.attachments = attachments;
        this.receipts = receipts;
        this.json = json;
    }

    public AfterSaleResponse create(
            String orderIdValue,
            String orderItemIdValue,
            JsonNode body,
            String idempotencyKeyValue) {
        Long customerId = access.requireCustomerId();
        Long orderId = ChallengeBRequestParser.parseId(orderIdValue, "订单");
        Long orderItemId = ChallengeBRequestParser.parseId(orderItemIdValue, "订单明细");
        Long ownerId = orders.findCustomerIdById(orderId)
                .orElseThrow(() -> new NotFoundException("订单不存在", 40405));
        if (!customerId.equals(ownerId)) {
            throw new ApiBusinessException(403, 40302, "无权操作", null);
        }
        ChallengeBRequestParser.requireObjectWithFields(body, "quantity", "title", "description", "attachmentIds");
        String key = ChallengeBRequestParser.requireIdempotencyKey(idempotencyKeyValue);
        Request request = parseRequest(body);
        String requestHash = hash(new RequestDigest(orderId, orderItemId, request));

        return (AfterSaleResponse) transactions.run(orderId, customerId, order -> {
            var prior = receipts.findByCustomerIdAndOperationTypeAndRequestKey(
                    customerId, ReceiptOperationType.AFTER_SALE_SUBMIT, key);
            if (prior.isPresent()) {
                if (!requestHash.equals(prior.get().getRequestHash())) {
                    throw new ApiBusinessException(
                            409, 41013, "同一请求键不能用于不同请求", null);
                }
                return decode(prior.get());
            }

            if (order.getStatus() == OrderStatus.CANCELLED) {
                throw ChallengeCTransactions.error(40911, "订单已取消");
            }
            if (order.getStatus() != OrderStatus.SHIPPED && order.getStatus() != OrderStatus.COMPLETED) {
                throw ChallengeCTransactions.error(41009, "当前订单状态不可申请售后");
            }
            OrderItem orderItem = orderItems.findByIdAndOrderIdForUpdate(orderItemId, orderId)
                    .orElseThrow(() -> new NotFoundException("订单明细不存在", 40405));
            transactions.em.refresh(orderItem, jakarta.persistence.LockModeType.PESSIMISTIC_WRITE);
            if (request.quantity().compareTo(orderItem.getQuantitySnapshot()) > 0) {
                throw new ApiBusinessException(400, 40001, "售后数量不能超过购买数量", null);
            }
            if (applications.findByOrderItemId(orderItemId).isPresent()) {
                throw ChallengeCTransactions.error(41010, "该商品已申请过售后");
            }

            List<com.team.shop.entity.AfterSaleAttachment> selectedAttachments =
                    lockAndValidateAttachments(request.attachmentIds(), customerId);
            var application = applications.saveAndFlush(new AfterSaleApplication(
                    orderItem,
                    order.getCustomer(),
                    request.quantity(),
                    request.title(),
                    request.description(),
                    transactions.now()));
            selectedAttachments.forEach(attachment -> attachment.bindTo(application));
            transactions.em.flush();

            AfterSaleResponse response = AfterSaleResponse.from(application, selectedAttachments, null);
            receipts.saveAndFlush(new OperationReceipt(
                    order.getCustomer(),
                    ReceiptOperationType.AFTER_SALE_SUBMIT,
                    key,
                    requestHash,
                    encode(response),
                    transactions.now()));
            return response;
        });
    }

    private List<com.team.shop.entity.AfterSaleAttachment> lockAndValidateAttachments(
            List<Long> attachmentIds,
            Long customerId) {
        if (attachmentIds.isEmpty()) {
            return List.of();
        }
        List<com.team.shop.entity.AfterSaleAttachment> selected =
                attachments.findAllByIdInForUpdate(attachmentIds);
        if (selected.size() != attachmentIds.size()) {
            throw new NotFoundException("售后附件不存在", 40406);
        }
        for (var attachment : selected) {
            if (!customerId.equals(attachment.getUploader().getId())) {
                throw new ApiBusinessException(403, 40302, "无权操作", null);
            }
            if (attachment.isBound()) {
                throw new ApiBusinessException(409, 40901, "售后附件已绑定其他申请", null);
            }
        }
        return selected;
    }

    private Request parseRequest(JsonNode body) {
        String quantityText = ChallengeBRequestParser.requireTextField(body, "quantity");
        BigInteger quantity;
        try {
            quantity = new BigInteger(quantityText);
        } catch (NumberFormatException e) {
            throw new ApiBusinessException(400, 40001, "售后数量必须为正整数", null);
        }
        if (quantity.signum() <= 0 || !quantity.toString().equals(quantityText)) {
            throw new ApiBusinessException(400, 40001, "售后数量必须为正整数", null);
        }

        JsonNode titleNode = body.get("title");
        if (titleNode != null && !titleNode.isNull() && !titleNode.isTextual()) {
            throw new ApiBusinessException(400, 40002, "请求字段格式不正确", null);
        }
        String title = titleNode != null && titleNode.isTextual() ? titleNode.textValue().trim() : "";
        if (title.isEmpty()) {
            throw new ApiBusinessException(400, 41011, "请填写标题", null);
        }

        String description = optionalText(body, "description");
        return new Request(quantity, title, description, attachmentIds(body.get("attachmentIds")));
    }

    private List<Long> attachmentIds(JsonNode value) {
        if (value == null || value.isNull()) {
            return List.of();
        }
        if (!value.isArray()) {
            throw new ApiBusinessException(400, 40002, "attachmentIds必须为数组", null);
        }
        LinkedHashSet<Long> ids = new LinkedHashSet<>();
        for (JsonNode node : value) {
            if (!node.isTextual()) {
                throw new ApiBusinessException(400, 40002, "售后附件ID格式不正确", null);
            }
            Long id = ChallengeBRequestParser.parseId(node.textValue(), "售后附件");
            if (!ids.add(id)) {
                throw new ApiBusinessException(400, 40002, "售后附件ID不能重复", null);
            }
        }
        return List.copyOf(ids);
    }

    private String optionalText(JsonNode body, String field) {
        JsonNode value = body.get(field);
        if (value == null || value.isNull()) {
            return null;
        }
        if (!value.isTextual()) {
            throw new ApiBusinessException(400, 40002, "请求字段格式不正确", null);
        }
        String text = value.textValue().trim();
        return text.isEmpty() ? null : text;
    }

    private String hash(RequestDigest request) {
        try {
            byte[] canonical = json.writeValueAsString(request).getBytes(java.nio.charset.StandardCharsets.UTF_8);
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(canonical));
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("售后请求摘要无法序列化", e);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 不可用", e);
        }
    }

    private String encode(AfterSaleResponse response) {
        try {
            return json.writeValueAsString(response);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("售后结果无法序列化", e);
        }
    }

    private AfterSaleResponse decode(OperationReceipt receipt) {
        try {
            return json.readValue(receipt.getResultPayload(), AfterSaleResponse.class);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("售后请求回执损坏", e);
        }
    }

    private record Request(BigInteger quantity, String title, String description, List<Long> attachmentIds) {
    }

    private record RequestDigest(Long orderId, Long orderItemId, Request request) {
    }
}
