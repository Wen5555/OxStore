package com.team.shop.service;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

/**
 * Delivery of login codes. No SMS provider is connected, so code login is off unless an operator names a directory
 * that stands in for the buyers' phones ({@code shop.sms.outbox-dir}): each code is written to {@code <number>.txt}
 * there, readable only by whoever can read the server's files. The code never goes into a response or the log.
 */
@Component
public class PhoneCodeSender {
    private final Path outbox;

    public PhoneCodeSender(@Value("${shop.sms.outbox-dir:}") String directory) {
        this.outbox = directory == null || directory.isBlank() ? null : Path.of(directory.trim());
    }

    public boolean enabled() {
        return outbox != null;
    }

    /** {@code number} must already be normalized (eleven digits), so it is safe as a file name. */
    public void deliver(String number, String code) {
        try {
            Files.createDirectories(outbox);
            Files.writeString(outbox.resolve(number + ".txt"), code + System.lineSeparator(), StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new UncheckedIOException("无法写入短信收件目录", e);
        }
    }
}
