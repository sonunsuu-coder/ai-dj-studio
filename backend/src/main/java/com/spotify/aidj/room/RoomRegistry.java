package com.spotify.aidj.room;

import com.spotify.aidj.exception.ApiException;
import org.springframework.stereotype.Component;

import java.util.Collection;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;

@Component
public class RoomRegistry {

    private final ConcurrentMap<String, RoomState> rooms = new ConcurrentHashMap<>();

    public Optional<RoomState> find(String loungeId) {
        return Optional.ofNullable(rooms.get(loungeId));
    }

    public RoomState require(String loungeId) {
        RoomState room = rooms.get(loungeId);
        if (room == null) {
            throw ApiException.notFound("lounge_not_active", "Lounge is not active in memory");
        }
        return room;
    }

    public void put(RoomState state) {
        rooms.put(state.loungeId(), state);
    }

    public void remove(String loungeId) {
        rooms.remove(loungeId);
    }

    public Collection<RoomState> all() {
        return rooms.values();
    }

    public boolean contains(String loungeId) {
        return rooms.containsKey(loungeId);
    }
}
