package com.spotify.aidj.service;

import java.util.ArrayList;
import java.util.List;

/**
 * Camelot wheel value object. Valid codes are 1A-12A and 1B-12B.
 * Compatible relationships (Section 6.2): identical, same number opposite letter
 * (relative major/minor), or adjacent number on the same letter (wrapping 12 <-> 1).
 */
public record CamelotKey(int number, char letter) {

    public CamelotKey {
        if (number < 1 || number > 12) {
            throw new IllegalArgumentException("Camelot number must be between 1 and 12");
        }
        char normalized = Character.toUpperCase(letter);
        if (normalized != 'A' && normalized != 'B') {
            throw new IllegalArgumentException("Camelot letter must be A or B");
        }
        letter = normalized;
    }

    public static CamelotKey parse(String value) {
        if (value == null) {
            throw new IllegalArgumentException("Camelot key is required");
        }
        String trimmed = value.trim().toUpperCase();
        if (!trimmed.matches("^(1[0-2]|[1-9])[AB]$")) {
            throw new IllegalArgumentException("Camelot key must be 1A-12A or 1B-12B");
        }
        int number = Integer.parseInt(trimmed.substring(0, trimmed.length() - 1));
        return new CamelotKey(number, trimmed.charAt(trimmed.length() - 1));
    }

    public static boolean isValid(String value) {
        try {
            parse(value);
            return true;
        } catch (IllegalArgumentException ex) {
            return false;
        }
    }

    public static List<String> allCodes() {
        List<String> codes = new ArrayList<>(24);
        for (int number = 1; number <= 12; number++) {
            codes.add(number + "A");
            codes.add(number + "B");
        }
        return List.copyOf(codes);
    }

    public String code() {
        return number + String.valueOf(letter);
    }

    public boolean isAdjacentTo(CamelotKey other) {
        if (letter != other.letter) {
            return false;
        }
        int diff = Math.abs(number - other.number);
        return diff == 1 || diff == 11;
    }

    public String relationTo(CamelotKey other) {
        if (number == other.number && letter == other.letter) {
            return "same";
        }
        if (number == other.number) {
            return "relative";
        }
        if (isAdjacentTo(other)) {
            return "adjacent";
        }
        return "clash";
    }

    public boolean isCompatibleWith(CamelotKey other) {
        return !"clash".equals(relationTo(other));
    }
}
