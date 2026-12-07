package com.team.shop.controller.buyer;

import com.fasterxml.jackson.databind.JsonNode;
import com.team.shop.dto.ApiResponse;
import com.team.shop.dto.response.AddressResponse;
import com.team.shop.service.CustomerAddressService;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

@RestController
public class CustomerAddressController {
    private final CustomerAddressService addresses;

    public CustomerAddressController(CustomerAddressService addresses) {
        this.addresses = addresses;
    }

    @GetMapping("/api/me/addresses")
    public ApiResponse<List<AddressResponse>> listMine() {
        return ApiResponse.ok(addresses.listMine());
    }

    @PostMapping("/api/me/addresses")
    @ResponseStatus(HttpStatus.CREATED)
    public ApiResponse<AddressResponse> create(@RequestBody JsonNode body) {
        return ApiResponse.ok(addresses.create(body));
    }

    @PutMapping("/api/me/addresses/{addressId}")
    public ApiResponse<AddressResponse> update(
            @PathVariable String addressId,
            @RequestBody JsonNode body) {
        return ApiResponse.ok(addresses.update(addressId, body));
    }

    @DeleteMapping("/api/me/addresses/{addressId}")
    public ApiResponse<Void> delete(@PathVariable String addressId) {
        addresses.delete(addressId);
        return ApiResponse.ok(null);
    }

    @PutMapping("/api/me/addresses/{addressId}/default")
    public ApiResponse<AddressResponse> makeDefault(@PathVariable String addressId) {
        return ApiResponse.ok(addresses.makeDefault(addressId));
    }
}
