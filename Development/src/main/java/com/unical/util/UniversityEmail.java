package com.unical.util;

import java.util.regex.Pattern;

/** Shared normalization and syntax validation for University Email account fields. */
public final class UniversityEmail {
    private static final Pattern EMAIL = Pattern.compile(
            "^[A-Za-z0-9.!#$%&'*+/=?^_`{|}~-]+@[A-Za-z0-9](?:[A-Za-z0-9-]{0,61}[A-Za-z0-9])?(?:\\.[A-Za-z0-9](?:[A-Za-z0-9-]{0,61}[A-Za-z0-9])?)+$");

    private UniversityEmail() { }

    public static String normalizeAndValidate(String value) {
        if (value == null || value.isBlank())
            throw new IllegalArgumentException("University Email is required");
        String email = value.trim();
        int at = email.indexOf('@');
        String localPart = at < 0 ? "" : email.substring(0, at);
        String domain = at < 0 ? "" : email.substring(at + 1);
        if (email.length() > 254 || localPart.length() > 64 || domain.length() > 253
                || localPart.startsWith(".") || localPart.endsWith(".") || localPart.contains("..")
                || !EMAIL.matcher(email).matches())
            throw new IllegalArgumentException("Enter a valid University Email");
        return email;
    }
}
