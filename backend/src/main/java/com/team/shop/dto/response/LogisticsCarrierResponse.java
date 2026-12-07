package com.team.shop.dto.response;

import com.team.shop.entity.LogisticsCarrier;

public record LogisticsCarrierResponse(String code, String name) {
    public static LogisticsCarrierResponse from(LogisticsCarrier carrier) {
        return new LogisticsCarrierResponse(carrier.getCode(), carrier.getName());
    }
}
