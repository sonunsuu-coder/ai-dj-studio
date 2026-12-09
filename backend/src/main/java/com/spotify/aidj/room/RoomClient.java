package com.spotify.aidj.room;

/**
 * Transport-agnostic handle for a connected participant. The WebSocket layer supplies the
 * implementation; the room state never touches socket APIs directly.
 */
public interface RoomClient {
    String connectionId();
    String userId();
    String displayName();
    String role();
    long latencyMs();
    boolean isOpen();
    void send(String event, Object payload);
    void close();
}
