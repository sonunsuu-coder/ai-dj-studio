package com.spotify.aidj.security;

public record AuthUser(String id, String email, String displayName, String role) {

    public boolean isAdmin() {
        return Roles.ADMIN.equals(role);
    }

    public boolean isHost() {
        return Roles.HOST.equals(role);
    }

    public boolean isCoDj() {
        return Roles.CO_DJ.equals(role);
    }
}
