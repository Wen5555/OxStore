package com.team.shop.service;

import com.team.shop.domain.RefundSourceType;
import com.team.shop.dto.response.AfterSaleResponse;
import com.team.shop.dto.response.PageResponse;
import com.team.shop.entity.AfterSaleApplication;
import com.team.shop.entity.AfterSaleAttachment;
import com.team.shop.entity.RefundRecord;
import com.team.shop.exception.ApiBusinessException;
import com.team.shop.exception.NotFoundException;
import com.team.shop.exception.PaginationException;
import com.team.shop.repository.AfterSaleApplicationRepository;
import com.team.shop.repository.AfterSaleAttachmentRepository;
import com.team.shop.repository.RefundRecordRepository;
import com.team.shop.security.CustomerAccess;
import com.team.shop.security.UserIdentity;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;

@Service
public class AfterSaleQueryService {
    private static final int MAX_PAGE_SIZE = 100;

    private final CustomerAccess customerAccess;
    private final AfterSaleApplicationRepository applications;
    private final AfterSaleAttachmentRepository attachments;
    private final RefundRecordRepository refunds;

    public AfterSaleQueryService(
            CustomerAccess customerAccess,
            AfterSaleApplicationRepository applications,
            AfterSaleAttachmentRepository attachments,
            RefundRecordRepository refunds) {
        this.customerAccess = customerAccess;
        this.applications = applications;
        this.attachments = attachments;
        this.refunds = refunds;
    }

    @Transactional(readOnly = true)
    public AfterSaleResponse getMine(Long afterSaleId) {
        Long customerId = customerAccess.requireCustomerId();
        AfterSaleApplication application = applications.findById(afterSaleId)
                .orElseThrow(() -> new NotFoundException("售后申请不存在", 40407));
        if (!customerId.equals(application.getCustomer().getId())) {
            throw new ApiBusinessException(403, 40302, "无权操作", null);
        }
        return mapOne(application);
    }

    @Transactional(readOnly = true)
    public PageResponse<AfterSaleResponse> listAll(int page, int size, UserIdentity identity) {
        requireSeller(identity);
        validatePagination(page, size);
        Page<AfterSaleApplication> result = applications.findAllForAdmin(PageRequest.of(page - 1, size));
        List<AfterSaleResponse> items = mapAll(result.getContent());
        return new PageResponse<>(items, result.getNumber() + 1, result.getSize(),
                result.getTotalElements(), result.getTotalPages());
    }

    @Transactional(readOnly = true)
    public AfterSaleResponse getAny(Long afterSaleId, UserIdentity identity) {
        requireSeller(identity);
        AfterSaleApplication application = applications.findById(afterSaleId)
                .orElseThrow(() -> new NotFoundException("售后申请不存在", 40407));
        return mapOne(application);
    }

    private AfterSaleResponse mapOne(AfterSaleApplication application) {
        Long id = application.getId();
        List<AfterSaleAttachment> images = attachments.findByApplicationIdOrderByIdAsc(id);
        RefundRecord refund = refunds.findBySourceTypeAndSourceId(RefundSourceType.AFTER_SALE, id).orElse(null);
        return AfterSaleResponse.from(application, images, refund);
    }

    private List<AfterSaleResponse> mapAll(Collection<AfterSaleApplication> applications) {
        if (applications.isEmpty()) {
            return List.of();
        }
        List<Long> ids = applications.stream().map(AfterSaleApplication::getId).toList();
        Map<Long, List<AfterSaleAttachment>> imagesByApplication = attachments
                .findByApplicationIdInOrderByIdAsc(ids).stream()
                .collect(Collectors.groupingBy(image -> image.getApplication().getId()));
        Map<Long, RefundRecord> refundsByApplication = refunds
                .findBySourceTypeAndSourceIdIn(RefundSourceType.AFTER_SALE, ids).stream()
                .collect(Collectors.toMap(RefundRecord::getSourceId, Function.identity()));
        return applications.stream()
                .map(application -> AfterSaleResponse.from(
                        application,
                        imagesByApplication.getOrDefault(application.getId(), List.of()),
                        refundsByApplication.get(application.getId())))
                .toList();
    }

    private void validatePagination(int page, int size) {
        if (page < 1 || size < 1 || size > MAX_PAGE_SIZE) {
            throw new PaginationException("分页参数必须满足 page>=1 且 1<=size<=100");
        }
    }

    private void requireSeller(UserIdentity identity) {
        if (identity == null || !"SELLER".equals(identity.role())) {
            throw new ApiBusinessException(403, 40301, "无此权限", null);
        }
    }
}
