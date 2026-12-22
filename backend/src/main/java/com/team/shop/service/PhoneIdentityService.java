package com.team.shop.service;

import com.team.shop.domain.BusinessTime;
import com.team.shop.domain.MobilePhones;
import com.team.shop.entity.Customer;
import com.team.shop.exception.ApiBusinessException;
import com.team.shop.exception.BizException;
import com.team.shop.exception.PhoneIdentityConflictException;
import com.team.shop.exception.StateConflictException;
import com.team.shop.repository.CustomerPhoneConflictRepository;
import com.team.shop.repository.CustomerRepository;
import com.team.shop.repository.PhoneIdentityLockRepository;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.security.SecureRandom;
import java.util.Base64;
import java.util.regex.Pattern;

/**
 * Which account a mobile number belongs to (AG-016, D-U01). Registration, code login and checkout all come through here,
 * one at a time per number.
 *
 * <p>Callers that already run a transaction must run it at READ_COMMITTED, so that what another holder of the number's
 * lock committed is visible once this one gets the lock. Lock order: receipt, checkout session, phone and customer,
 * products by ascending id.
 */
@Service
public class PhoneIdentityService {
    private static final Pattern MOBILE_USERNAME = Pattern.compile("1[3-9][0-9]{9}");

    private final CustomerRepository customers;
    private final CustomerPhoneConflictRepository conflicts;
    private final PhoneIdentityLockRepository locks;
    private final PasswordEncoder encoder;
    private final SecureRandom random = new SecureRandom();

    public PhoneIdentityService(CustomerRepository customers, CustomerPhoneConflictRepository conflicts,
                                PhoneIdentityLockRepository locks, PasswordEncoder encoder) {
        this.customers = customers;
        this.conflicts = conflicts;
        this.locks = locks;
        this.encoder = encoder;
    }

    /**
     * The account that owns the number, created on first use (username = the number, a random password nobody knows).
     * The returned customer row stays locked until the caller's transaction ends.
     */
    @Transactional(isolation = Isolation.READ_COMMITTED)
    public Customer resolveOrCreate(String phone) {
        String number = MobilePhones.normalize(phone);
        if (number == null) {
            throw new BizException("手机号格式无效");
        }
        lock(number);
        requireNoConflict(number);
        Customer owner = customers.findByPhoneNormalized(number).orElse(null);
        if (owner == null) {
            if (customers.existsByUsername(number)) {
                throw new PhoneIdentityConflictException();
            }
            owner = customers.saveAndFlush(
                    new Customer(number, encoder.encode(randomPassword()), number, null, BusinessTime.now()));
        }
        return customers.findByIdForUpdate(owner.getId()).orElseThrow();
    }

    /**
     * Password registration. A number has one account; a username that looks like a mobile number is reserved for the
     * holder of that number, because it is the username automatic registration will use. Runs inside register's
     * transaction and keeps the number locked until the new account is committed.
     */
    @Transactional(propagation = Propagation.MANDATORY)
    public void checkRegistration(String username, String phone) {
        String number = MobilePhones.normalize(phone);
        if (MOBILE_USERNAME.matcher(username).matches() && !username.equals(number)) {
            // its own code: the registration page replaces 40001 messages with a generic one
            throw new ApiBusinessException(400, 40006, "手机号格式的用户名只能使用本人手机号", null);
        }
        if (number == null) {
            return;
        }
        lock(number);
        requireNoConflict(number);
        if (customers.existsByPhoneNormalized(number)) {
            throw new StateConflictException("该手机号已注册", 40918);
        }
    }

    /** Holds the number's lock until the surrounding transaction ends. */
    @Transactional(propagation = Propagation.MANDATORY)
    public void lock(String number) {
        locks.ensureRow(number);
        locks.lockRow(number).orElseThrow();
    }

    private void requireNoConflict(String number) {
        if (conflicts.existsByPhoneNormalizedAndResolvedAtIsNull(number)) {
            throw new PhoneIdentityConflictException();
        }
    }

    private String randomPassword() {
        byte[] bytes = new byte[24];
        random.nextBytes(bytes);
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
    }
}
