package com.team.shop.domain;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * The one rule for which account a phone number belongs to (AG-016, D-U01). The V14 migration applies the same rule in
 * SQL; change both together.
 */
public final class MobilePhones {
    private static final Pattern MOBILE = Pattern.compile("^(?:\\+86|0086|86)?(1[3-9][0-9]{9})$");

    private MobilePhones() {
    }

    /** The 11-digit mainland mobile number, or null when the text is not one (such a phone identifies nobody). */
    public static String normalize(String phone) {
        if (phone == null) {
            return null;
        }
        Matcher matcher = MOBILE.matcher(phone.replace(" ", "").replace("\t", "").replace("-", ""));
        return matcher.matches() ? matcher.group(1) : null;
    }
}
