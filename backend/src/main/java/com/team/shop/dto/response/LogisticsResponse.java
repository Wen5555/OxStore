package com.team.shop.dto.response;

import com.team.shop.entity.OrderLogistics;

public record LogisticsResponse(
        String carrierCode,
        String carrierName,
        String trackingNo,
        String status,
        String statusTime,
        String exceptionMessage) {

    public static LogisticsResponse from(OrderLogistics logistics) {
        return new LogisticsResponse(
                logistics.getCarrier().getCode(),
                logistics.getCarrier().getName(),
                logistics.getTrackingNo(),
                logistics.getStatus() == null ? null : logistics.getStatus().name(),
                logistics.getStatusTime() == null ? null : logistics.getStatusTime().toString(),
                logistics.getExceptionMessage());
    }
}
