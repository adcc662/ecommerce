package com.example.ecommerce.util;

import java.util.Locale;

/** The one form in which email addresses are stored, looked up and counted. */
public final class Emails {

    private Emails() {
    }

    /** Trimmed and lower case, so the same address always finds the same account; null becomes "". */
    public static String normalize(String email) {
        return email == null ? "" : email.trim().toLowerCase(Locale.ROOT);
    }
}
