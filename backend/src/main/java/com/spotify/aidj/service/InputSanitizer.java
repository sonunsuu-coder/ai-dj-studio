package com.spotify.aidj.service;

import java.util.regex.Pattern;

public final class InputSanitizer {

    private static final Pattern HTML_TAG = Pattern.compile("<[^>]*>");
    private static final Pattern CONTROL = Pattern.compile("[\\p{Cntrl}&&[^\\n\\t]]");
    private static final Pattern MULTI_SPACE = Pattern.compile("[ \\t]{2,}");

    private InputSanitizer() {
    }

    public static String chat(String raw, int maxLength) {
        if (raw == null) {
            return "";
        }
        String cleaned = HTML_TAG.matcher(raw).replaceAll("");
        cleaned = CONTROL.matcher(cleaned).replaceAll("");
        cleaned = MULTI_SPACE.matcher(cleaned).replaceAll(" ");
        cleaned = cleaned.trim();
        if (cleaned.length() > maxLength) {
            cleaned = cleaned.substring(0, maxLength).trim();
        }
        return cleaned;
    }

    public static String plain(String raw, int maxLength) {
        return chat(raw, maxLength);
    }
}
