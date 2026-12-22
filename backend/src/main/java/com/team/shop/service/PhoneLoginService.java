package com.team.shop.service;

import com.team.shop.domain.MobilePhones;
import com.team.shop.dto.response.LoginResult;
import com.team.shop.entity.Customer;
import com.team.shop.exception.ApiBusinessException;
import com.team.shop.exception.BizException;
import com.team.shop.repository.CustomerRepository;
import com.team.shop.security.JwtUtil;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;

/** AG-029: mobile number + code login, and the password a buyer may set right after it. */
@Service
public class PhoneLoginService {
    static final Duration PASSWORD_WINDOW = Duration.ofMinutes(15);

    private final PhoneCodeService codes;
    private final PhoneCodeSender sender;
    private final PhoneIdentityService phones;
    private final CustomerRepository customers;
    private final PasswordEncoder encoder;
    private final JwtUtil jwt;

    public PhoneLoginService(PhoneCodeService codes, PhoneCodeSender sender, PhoneIdentityService phones,
                             CustomerRepository customers, PasswordEncoder encoder, JwtUtil jwt) {
        this.codes = codes;
        this.sender = sender;
        this.phones = phones;
        this.customers = customers;
        this.encoder = encoder;
        this.jwt = jwt;
    }

    public void sendCode(String phone) {
        if (!sender.enabled()) {
            throw new ApiBusinessException(503, 50301, "短信服务未开通，请使用用户名密码登录", null);
        }
        String number = requireNumber(phone);
        sender.deliver(number, codes.issue(number));
    }

    /**
     * Not transactional on purpose: the code is consumed in its own transaction (a wrong try stays counted), then the
     * account is found or created under the number's lock.
     */
    public LoginResult login(String phone, String code) {
        String number = requireNumber(phone);
        if (code == null || !codes.consume(number, code.trim())) {
            throw new ApiBusinessException(401, 40103, "验证码错误或已过期", null);
        }
        Customer customer = phones.resolveOrCreate(number);
        return new LoginResult(jwt.generatePhoneVerified(customer.getId(), customer.getUsername()),
                customer.getId(), "CUSTOMER", customer.getUsername());
    }

    /** Only a session that just proved it holds the number may set a password without knowing the old one. */
    @Transactional
    public void setPassword(Long customerId, String token, String newPassword) {
        Instant verifiedAt = jwt.phoneVerifiedAt(token);
        if (verifiedAt == null || verifiedAt.plus(PASSWORD_WINDOW).isBefore(Instant.now())) {
            throw new ApiBusinessException(403, 40302, "请使用手机验证码重新登录后再设置密码", null);
        }
        // BCrypt ignores everything past 72 bytes, so longer passwords are refused instead of silently shortened
        if (newPassword == null || newPassword.length() < 8
                || newPassword.getBytes(StandardCharsets.UTF_8).length > 72) {
            throw new BizException("密码长度须为 8 到 72 个字符");
        }
        customers.findByIdForUpdate(customerId)
                .orElseThrow(() -> new ApiBusinessException(401, 40101, "请重新登录", null))
                .changePassword(encoder.encode(newPassword));
    }

    private static String requireNumber(String phone) {
        String number = MobilePhones.normalize(phone);
        if (number == null) {
            throw new BizException("手机号格式无效");
        }
        return number;
    }
}
