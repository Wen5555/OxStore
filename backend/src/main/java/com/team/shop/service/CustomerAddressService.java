package com.team.shop.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.team.shop.domain.BusinessTime;
import com.team.shop.dto.request.ChallengeBRequestParser;
import com.team.shop.dto.response.AddressResponse;
import com.team.shop.entity.Customer;
import com.team.shop.entity.CustomerAddress;
import com.team.shop.exception.ApiBusinessException;
import com.team.shop.exception.UnauthorizedException;
import com.team.shop.repository.CustomerAddressRepository;
import com.team.shop.repository.CustomerRepository;
import com.team.shop.security.CustomerAccess;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.List;

@Service
public class CustomerAddressService {
    private final CustomerAccess access;
    private final CustomerRepository customers;
    private final CustomerAddressRepository addresses;

    public CustomerAddressService(
            CustomerAccess access,
            CustomerRepository customers,
            CustomerAddressRepository addresses) {
        this.access = access;
        this.customers = customers;
        this.addresses = addresses;
    }

    @Transactional(readOnly = true)
    public List<AddressResponse> listMine() {
        Long customerId = access.requireCustomerId();
        return addresses.findByCustomerIdOrderByIdAsc(customerId).stream()
                .map(AddressResponse::from)
                .toList();
    }

    @Transactional
    public AddressResponse create(JsonNode body) {
        Long customerId = access.requireCustomerId();
        ChallengeBRequestParser.requireObjectWithFields(body, "recipient", "phone", "region", "detail", "isDefault");
        AddressFields fields = parseFields(body);
        boolean requestedDefault = optionalBoolean(body, "isDefault", false);

        lockCustomer(customerId);
        List<CustomerAddress> current = addresses.findAllByCustomerIdForUpdate(customerId);
        boolean makeDefault = current.isEmpty() || requestedDefault;
        LocalDateTime now = BusinessTime.now();
        if (makeDefault) {
            addresses.clearDefault(customerId, now);
        }
        Customer customer = customers.findById(customerId)
                .orElseThrow(() -> new UnauthorizedException("请重新登录"));
        CustomerAddress address = addresses.saveAndFlush(new CustomerAddress(
                customer, fields.recipient(), fields.phone(), fields.region(), fields.detail(), makeDefault, now));
        return AddressResponse.from(address);
    }

    @Transactional
    public AddressResponse update(String addressId, JsonNode body) {
        Long customerId = access.requireCustomerId();
        ChallengeBRequestParser.requireObjectWithFields(body, "recipient", "phone", "region", "detail");
        AddressFields fields = parseFields(body);

        lockCustomer(customerId);
        Long id = ChallengeBRequestParser.parseId(addressId, "地址");
        CustomerAddress address = addresses.findByIdAndCustomerIdForUpdate(id, customerId)
                .orElseThrow(CustomerAddressService::notOwner);
        address.edit(fields.recipient(), fields.phone(), fields.region(), fields.detail(), BusinessTime.now());
        return AddressResponse.from(address);
    }

    @Transactional
    public void delete(String addressId) {
        Long customerId = access.requireCustomerId();
        lockCustomer(customerId);
        Long id = ChallengeBRequestParser.parseId(addressId, "地址");
        CustomerAddress address = addresses.findByIdAndCustomerIdForUpdate(id, customerId)
                .orElseThrow(CustomerAddressService::notOwner);
        addresses.delete(address);
    }

    @Transactional
    public AddressResponse makeDefault(String addressId) {
        Long customerId = access.requireCustomerId();
        lockCustomer(customerId);
        Long id = ChallengeBRequestParser.parseId(addressId, "地址");
        CustomerAddress address = addresses.findByIdAndCustomerIdForUpdate(id, customerId)
                .orElseThrow(CustomerAddressService::notOwner);
        LocalDateTime now = BusinessTime.now();
        if (!address.isDefaultAddress()) {
            addresses.clearDefault(customerId, now);
            CustomerAddress refreshed = addresses.findByIdAndCustomerIdForUpdate(id, customerId)
                    .orElseThrow(CustomerAddressService::notOwner);
            refreshed.markDefault(true, now);
            address = refreshed;
        }
        return AddressResponse.from(address);
    }

    private Customer lockCustomer(Long customerId) {
        return customers.findByIdForUpdate(customerId)
                .orElseThrow(() -> new UnauthorizedException("请重新登录"));
    }

    private static AddressFields parseFields(JsonNode body) {
        return new AddressFields(
                requiredText(body, "recipient"),
                requiredText(body, "phone"),
                optionalText(body, "region"),
                requiredText(body, "detail"));
    }

    private static String requiredText(JsonNode body, String field) {
        String value = ChallengeBRequestParser.requireTextField(body, field).trim();
        if (value.isEmpty()) {
            throw new ApiBusinessException(400, 40001, "地址信息不能为空", null);
        }
        return value;
    }

    private static String optionalText(JsonNode body, String field) {
        JsonNode value = body.get(field);
        if (value == null || value.isNull()) {
            return null;
        }
        if (!value.isTextual()) {
            throw new ApiBusinessException(400, 40002, "请求字段格式不正确", null);
        }
        String trimmed = value.textValue().trim();
        return trimmed.isEmpty() ? null : trimmed;
    }

    private static boolean optionalBoolean(JsonNode body, String field, boolean defaultValue) {
        JsonNode value = body.get(field);
        if (value == null || value.isNull()) {
            return defaultValue;
        }
        if (!value.isBoolean()) {
            throw new ApiBusinessException(400, 40002, "请求字段格式不正确", null);
        }
        return value.booleanValue();
    }

    private static ApiBusinessException notOwner() {
        return new ApiBusinessException(403, 40302, "无权操作", null);
    }

    private record AddressFields(String recipient, String phone, String region, String detail) {
    }
}
