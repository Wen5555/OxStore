package com.team.shop.domain;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
public final class BusinessTime {
    private static final ZoneId ZONE = ZoneId.of("Asia/Shanghai");
    /** ISO 8601 in UTC with a trailing Z and always with seconds, e.g. 2026-12-19T02:00:00Z. */
    private static final DateTimeFormatter UTC_ISO = DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm:ss'Z'");
    private BusinessTime() { }
    public static LocalDateTime now() { return LocalDateTime.now(ZONE); }

    /**
     * Business timestamps are stored as Asia/Shanghai local time. This converts one to ISO 8601 UTC for the
     * outside world, whatever time zone the JVM happens to run in.
     */
    public static String toIsoUtc(LocalDateTime businessTime) {
        return businessTime.atZone(ZONE).withZoneSameInstant(ZoneOffset.UTC).format(UTC_ISO);
    }
}
