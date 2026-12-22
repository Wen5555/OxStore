package com.team.shop;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.team.shop.domain.BusinessTime;
import com.team.shop.domain.MobilePhones;
import com.team.shop.entity.Customer;
import com.team.shop.entity.CustomerPhoneConflict;
import com.team.shop.exception.ApiBusinessException;
import com.team.shop.exception.BizException;
import com.team.shop.exception.PhoneIdentityConflictException;
import com.team.shop.repository.CustomerPhoneConflictRepository;
import com.team.shop.repository.CustomerRepository;
import com.team.shop.service.PhoneCodeService;
import com.team.shop.service.PhoneIdentityService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.web.servlet.MockMvc;

import java.nio.charset.StandardCharsets;
import java.sql.Timestamp;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

/**
 * AG-016 / PB-AG08: one account per mobile number, historic conflicts left to a person, hashed single-use codes.
 * Runs on H2 by default. To check the locking on MySQL, load db/schema.sql into an empty database and pass
 * -Dox.phone.db.url, .driver, .user, .password and -Dox.phone.db.ddl=none.
 */
@SpringBootTest(properties = {
        "spring.datasource.url=${ox.phone.db.url:jdbc:h2:mem:phone_identity;MODE=MySQL;DB_CLOSE_DELAY=-1;LOCK_TIMEOUT=15000}",
        "spring.datasource.driver-class-name=${ox.phone.db.driver:org.h2.Driver}",
        "spring.datasource.username=${ox.phone.db.user:sa}", "spring.datasource.password=${ox.phone.db.password:}",
        "spring.jpa.hibernate.ddl-auto=${ox.phone.db.ddl:create-drop}", "shop.jwt.secret=7f8c1a204b6d4590a31879cde052bf64",
        "shop.admin.initial-password=Test-Pass-9931!"})
@AutoConfigureMockMvc
class PhoneIdentityIntegrationTest {
    private static final AtomicInteger NUMBERS = new AtomicInteger();

    @Autowired MockMvc mvc;
    @Autowired ObjectMapper json;
    @Autowired JdbcTemplate db;
    @Autowired CustomerRepository customers;
    @Autowired CustomerPhoneConflictRepository conflicts;
    @Autowired PhoneIdentityService identity;
    @Autowired PhoneCodeService codes;
    @Autowired PasswordEncoder encoder;

    private static String number() {
        return "139" + String.format("%08d", NUMBERS.incrementAndGet());
    }

    private static String username() {
        return "u" + UUID.randomUUID().toString().substring(0, 10);
    }

    private JsonNode register(String username, String phone) throws Exception {
        String body = mvc.perform(post("/api/auth/register").contentType("application/json")
                        .content(json.writeValueAsString(java.util.Map.of(
                                "username", username, "password", "customer-pass-8", "phone", phone))))
                .andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
        return json.readTree(body);
    }

    private int accountsFor(String number) {
        return db.queryForObject("select count(*) from customer where phone_normalized=?", Integer.class, number);
    }

    @Test void normalizesOnlyMainlandMobileNumbers() {
        for (String written : List.of("13800000001", " 138 0000 0001", "138-0000-0001", "+8613800000001",
                "+86 138-0000-0001", "8613800000001", "008613800000001")) {
            assertEquals("13800000001", MobilePhones.normalize(written), written);
        }
        for (String other : List.of("12800000001", "1380000000", "138000000011", "0571-88888888", "abc", "",
                "+113800000001", "１３８００００００００１")) {
            assertNull(MobilePhones.normalize(other), other);
        }
        assertNull(MobilePhones.normalize(null));
    }

    @Test void oneMobileNumberHasOneAccountHoweverItIsWritten() throws Exception {
        String number = number();
        assertEquals(0, register(username(), number).path("code").asInt());
        JsonNode again = register(username(), "+86 " + number);
        assertEquals(40918, again.path("code").asInt());
        assertEquals("该手机号已注册", again.path("message").asText());
        // surrounding whitespace is stripped before the check, not only before the row is written
        assertEquals(40918, register(username(), number + "\n").path("code").asInt());
        assertEquals(1, accountsFor(number));
    }

    @Test void textThatIsNotAMobileNumberStaysUnrestricted() throws Exception {
        assertEquals(0, register(username(), "0571-88888888").path("code").asInt());
        assertEquals(0, register(username(), "0571-88888888").path("code").asInt());
    }

    @Test void aPhoneLikeUsernameBelongsToTheHolderOfThatNumber() throws Exception {
        String taken = number();
        JsonNode squat = register(taken, number());
        assertEquals("手机号格式的用户名只能使用本人手机号", squat.path("message").asText());
        assertEquals(0, register(taken, taken).path("code").asInt());
    }

    @Test void resolveCreatesOnceAndThenReusesTheAccount() {
        String number = number();
        Customer created = identity.resolveOrCreate("+86" + number);
        assertEquals(number, created.getUsername());
        assertEquals(number, created.getPhone());
        assertNotNull(created.getPasswordHash());
        assertFalse(encoder.matches(number, created.getPasswordHash()));
        assertEquals(created.getId(), identity.resolveOrCreate(number).getId());
        assertEquals(1, accountsFor(number));
    }

    @Test void resolveReusesAPasswordAccountAndRejectsNonsense() throws Exception {
        String number = number();
        String name = username();
        register(name, number);
        assertEquals(name, identity.resolveOrCreate(number).getUsername());
        assertThrows(BizException.class, () -> identity.resolveOrCreate("0571-88888888"));
    }

    @Test void anUnresolvedConflictStopsEveryWayOfAttributingTheNumber() throws Exception {
        String number = number();
        Customer someone = customers.save(new Customer(username(), "x", "not-a-mobile", null, BusinessTime.now()));
        CustomerPhoneConflict conflict = conflicts.save(
                new CustomerPhoneConflict(number, someone.getId(), "DUPLICATE_PHONE", BusinessTime.now()));
        assertThrows(PhoneIdentityConflictException.class, () -> identity.resolveOrCreate(number));
        assertEquals(40919, register(username(), number).path("code").asInt());
        assertEquals(0, accountsFor(number));

        conflict.resolve(BusinessTime.now(), "checked with the buyer");
        conflicts.save(conflict);
        assertEquals(number, identity.resolveOrCreate(number).getUsername());
    }

    @Test void anOtherwiseUnusedNumberTakenAsUsernameIsAConflict() {
        String number = number();
        customers.save(new Customer(number, "x", "not-a-mobile", null, BusinessTime.now()));
        assertThrows(PhoneIdentityConflictException.class, () -> identity.resolveOrCreate(number));
    }

    @Test void tenFirstTimeCallersGetTheSameAccount() throws Exception {
        String number = number();
        List<Long> ids = race(10, i -> identity.resolveOrCreate(number).getId());
        assertEquals(1, ids.stream().distinct().count());
        assertEquals(1, accountsFor(number));
    }

    @Test void registrationAndResolutionCannotBothCreateAnAccount() throws Exception {
        String number = number();
        List<Integer> results = race(8, i -> {
            if (i % 2 == 0) {
                identity.resolveOrCreate(number);
                return 0;
            }
            return register(username(), number).path("code").asInt();
        });
        assertEquals(1, accountsFor(number));
        for (int code : results) {
            assertTrue(code == 0 || code == 40918, "unexpected result " + code);
        }
    }

    @Test void aCodeIsStoredHashedAndWorksExactlyOnce() {
        String number = number();
        String code = codes.issue(number);
        assertTrue(code.matches("[0-9]{6}"));
        String stored = db.queryForObject("select code_hash from phone_verification_code where phone_normalized=?",
                String.class, number);
        assertFalse(stored.contains(code));
        assertTrue(encoder.matches(code, stored));
        assertTrue(codes.consume("+86" + number, code));
        assertFalse(codes.consume(number, code));
    }

    @Test void fiveWrongTriesUseUpTheCode() {
        String number = number();
        String code = codes.issue(number);
        String wrong = code.equals("000000") ? "000001" : "000000";
        for (int i = 0; i < 5; i++) {
            assertFalse(codes.consume(number, wrong));
        }
        assertFalse(codes.consume(number, code));
    }

    @Test void anExpiredCodeAndAnOlderCodeAreRefused() {
        String number = number();
        String first = codes.issue(number);
        ApiBusinessException tooSoon = assertThrows(ApiBusinessException.class, () -> codes.issue(number));
        assertEquals(429, tooSoon.getStatus());
        age(number, 2);
        String second = codes.issue(number);
        if (!first.equals(second)) {
            assertFalse(codes.consume(number, first));
        }
        age(number, 10);
        assertFalse(codes.consume(number, second));
    }

    @Test void aNumberGetsTwentyCodesADay() {
        String number = number();
        for (int i = 0; i < 20; i++) {
            codes.issue(number);
            age(number, 2);
        }
        ApiBusinessException spent = assertThrows(ApiBusinessException.class, () -> codes.issue(number));
        assertEquals(42902, spent.getCode());
        age(number, 24 * 60);
        codes.issue(number);
    }

    /** Moves the stored codes of a number into the past. */
    private void age(String number, int minutes) {
        db.query("select id, created_at, expires_at from phone_verification_code where phone_normalized=?", row -> {
            db.update("update phone_verification_code set created_at=?, expires_at=? where id=?",
                    Timestamp.valueOf(row.getTimestamp(2).toLocalDateTime().minusMinutes(minutes)),
                    Timestamp.valueOf(row.getTimestamp(3).toLocalDateTime().minusMinutes(minutes)), row.getLong(1));
        }, number);
    }

    private interface Indexed<T> {
        T run(int index) throws Exception;
    }

    private <T> List<T> race(int threads, Indexed<T> task) throws Exception {
        ExecutorService pool = Executors.newFixedThreadPool(threads);
        CountDownLatch start = new CountDownLatch(1);
        try {
            List<Future<T>> futures = new ArrayList<>();
            for (int i = 0; i < threads; i++) {
                int index = i;
                Callable<T> call = () -> {
                    start.await();
                    return task.run(index);
                };
                futures.add(pool.submit(call));
            }
            start.countDown();
            List<T> results = new ArrayList<>();
            for (Future<T> future : futures) {
                results.add(future.get(60, TimeUnit.SECONDS));
            }
            return results;
        } finally {
            pool.shutdownNow();
        }
    }
}
