package com.team.shop.dto.response;

import com.team.shop.entity.CustomerAddress;

public record AddressResponse(
        String addressId,
        String recipient,
        String phone,
        String region,
        String detail,
        boolean isDefault) {

    public static AddressResponse from(CustomerAddress address) {
        return new AddressResponse(
                address.getId().toString(),
                address.getRecipient(),
                address.getPhone(),
                address.getRegion(),
                address.getDetail(),
                address.isDefaultAddress());
    }
}
