package com.spotify.aidj.security;

import java.util.Set;

public final class Roles {
    public static final String LISTENER = "LISTENER";
    public static final String CO_DJ = "CO_DJ";
    public static final String HOST = "HOST";
    public static final String ADMIN = "ADMIN";

    public static final Set<String> ALL = Set.of(LISTENER, CO_DJ, HOST, ADMIN);

    private Roles() {
    }

    public static boolean isValid(String role) {
        return role != null && ALL.contains(role);
    }
}
