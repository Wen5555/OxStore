package com.team.shop.service;

import com.team.shop.domain.BusinessTime;
import com.team.shop.domain.MobilePhones;
import com.team.shop.entity.PhoneVerificationCode;
import com.team.shop.exception.ApiBusinessException;
import com.team.shop.exception.BizException;
import com.team.shop.repository.PhoneVerificationCodeRepository;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.security.SecureRandom;
import java.time.Duration;
import java.time.LocalDateTime;

/**
 * Login codes (AG-016): valid for five minutes, at most five wrong tries, used once, newest one only, one new code per
 * number per minute and twenty per day, so guessing gets at most a hundred tries a day against one number. Delivery and the login endpoint belong to AG-029; neither the code nor the number is logged here.
 */
@Service
public class PhoneCodeService {
    static final Duration LIFETIME = Duration.ofMinutes(5);
    static final Duration RESEND_INTERVAL = Duration.ofSeconds(60);
    static final int MAX_FAILED_ATTEMPTS = 5;
    static final int MAX_CODES_PER_DAY = 20;

    private final PhoneVerificationCodeRepository codes;
    private final PhoneIdentityService phones;
    private final PasswordEncoder encoder;
    private final SecureRandom random = new SecureRandom();

    public PhoneCodeService(PhoneVerificationCodeRepository codes, PhoneIdentityService phones,
                            PasswordEncoder encoder) {
        this.codes = codes;
        this.phones = phones;
        this.encoder = encoder;
    }

    /** A new six-digit code for the number; the returned text is the only copy, for the caller to deliver. */
    @Transactional(isolation = Isolation.READ_COMMITTED)
    public String issue(String phone) {
        String number = requireNumber(phone);
        phones.lock(number);
        LocalDateTime now = BusinessTime.now();
        boolean tooSoon = codes.findFirstByPhoneNormalizedOrderByIdDesc(number)
                .map(last -> last.getCreatedAt().plus(RESEND_INTERVAL).isAfter(now)).orElse(false);
        if (tooSoon) {
            throw new ApiBusinessException(429, 42901, "验证码发送过于频繁，请稍后再试", null);
        }
        if (codes.countByPhoneNormalizedAndCreatedAtAfter(number, now.minusDays(1)) >= MAX_CODES_PER_DAY) {
            throw new ApiBusinessException(429, 42902, "该手机号今天的验证码次数已用完，请使用密码登录或明天再试", null);
        }
        String code = String.format("%06d", random.nextInt(1_000_000));
        codes.save(new PhoneVerificationCode(number, encoder.encode(code), now, now.plus(LIFETIME)));
        return code;
    }

    /**
     * True exactly once for the right code. Runs in its own transaction so a wrong try stays counted even if the caller
     * rolls back; call it before, not inside, a transaction that holds the number's lock.
     */
    @Transactional(propagation = Propagation.REQUIRES_NEW, isolation = Isolation.READ_COMMITTED)
    public boolean consume(String phone, String code) {
        String number = requireNumber(phone);
        phones.lock(number);
        LocalDateTime now = BusinessTime.now();
        PhoneVerificationCode latest = codes.findFirstByPhoneNormalizedOrderByIdDesc(number).orElse(null);
        if (latest == null || code == null || !latest.isUsable(now, MAX_FAILED_ATTEMPTS)) {
            return false;
        }
        if (!encoder.matches(code, latest.getCodeHash())) {
            latest.recordFailure();
            return false;
        }
        latest.consume(now);
        return true;
    }

    private static String requireNumber(String phone) {
        String number = MobilePhones.normalize(phone);
        if (number == null) {
            throw new BizException("手机号格式无效");
        }
        return number;
    }
}
