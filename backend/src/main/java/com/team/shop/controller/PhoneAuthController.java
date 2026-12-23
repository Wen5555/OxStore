package com.team.shop.controller;

import com.fasterxml.jackson.databind.JsonNode;
import com.team.shop.dto.ApiResponse;
import com.team.shop.dto.request.ChallengeBRequestParser;
import com.team.shop.dto.response.LoginResult;
import com.team.shop.security.CustomerAccess;
import com.team.shop.service.PhoneLoginService;
import org.springframework.http.HttpHeaders;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RestController;

/** AG-029: code login under {@code /api/auth/phone} (public) and the buyer's password under {@code /api/me}. */
@RestController
public class PhoneAuthController {
    private final PhoneLoginService logins;
    private final CustomerAccess access;

    public PhoneAuthController(PhoneLoginService logins, CustomerAccess access) {
        this.logins = logins;
        this.access = access;
    }

    @PostMapping("/api/auth/phone/code")
    public ApiResponse<Void> code(@RequestBody JsonNode body) {
        ChallengeBRequestParser.requireObjectWithFields(body, "phone");
        logins.sendCode(ChallengeBRequestParser.requireTextField(body, "phone"));
        return ApiResponse.ok("验证码已发送", null);
    }

    @PostMapping("/api/auth/phone/login")
    public ApiResponse<LoginResult> login(@RequestBody JsonNode body) {
        ChallengeBRequestParser.requireObjectWithFields(body, "phone", "code");
        return ApiResponse.ok(logins.login(ChallengeBRequestParser.requireTextField(body, "phone"),
                ChallengeBRequestParser.requireTextField(body, "code")));
    }

    @PutMapping("/api/me/password")
    public ApiResponse<Void> password(@RequestBody JsonNode body,
                                      @RequestHeader(HttpHeaders.AUTHORIZATION) String authorization) {
        ChallengeBRequestParser.requireObjectWithFields(body, "newPassword");
        logins.setPassword(access.requireCustomerId(), authorization.substring("Bearer ".length()),
                ChallengeBRequestParser.requireTextField(body, "newPassword"));
        return ApiResponse.ok("登录密码已更新", null);
    }
}
