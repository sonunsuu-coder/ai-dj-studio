package com.spotify.aidj.service;

import com.spotify.aidj.domain.DjLounge;
import com.spotify.aidj.domain.Track;
import com.spotify.aidj.dto.LoungeDtos;
import com.spotify.aidj.exception.ApiException;
import com.spotify.aidj.repository.DjLoungeRepository;
import com.spotify.aidj.room.RoomState;
import com.spotify.aidj.security.AuthUser;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;
import reactor.core.publisher.Mono;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.when;

/**
 * Queue state machine tests against the real RoomState + QueueService, with persistence
 * collaborators mocked out. Covers add/duplicate/playing guards, vote reordering, promote,
 * remove, lock enforcement, RBAC, and concurrent voting.
 */
class QueueStateMachineTest {

    private static final String LOUNGE_ID = "lg_test";

    private final Map<String, Track> catalog = new LinkedHashMap<>();
    private QueueService queueService;
    private RoomState room;

    private final AuthUser host = new AuthUser("u_host", "host@test.local", "Host", "HOST");
    private final AuthUser listener = new AuthUser("u_listener", "listener@test.local", "Listener", "LISTENER");
    private final AuthUser coDj = new AuthUser("u_co", "co@test.local", "Co-DJ", "CO_DJ");
    private final AuthUser outsider = new AuthUser("u_outsider", "outsider@test.local", "Outsider", "LISTENER");

    @BeforeEach
    void setUp() {
        for (int i = 1; i <= 12; i++) {
            catalog.put("t" + i, Track.builder()
                    .id("t" + i)
                    .title("Track " + i)
                    .artist("Test Artist")
                    .durationSeconds(120)
                    .bpm(124)
                    .camelotKey("8A")
                    .energy(0.6)
                    .valence(0.5)
                    .genre("Test")
                    .createdAt(0)
                    .build());
        }

        TrackService trackService = Mockito.mock(TrackService.class);
        when(trackService.requireTrack(anyString()))
                .thenAnswer(invocation -> Mono.justOrEmpty(catalog.get(invocation.getArgument(0, String.class))));

        queueService = new QueueService(
                trackService,
                Mockito.mock(DjLoungeRepository.class),
                Mockito.mock(AiDjService.class),
                Mockito.mock(ChatService.class),
                Mockito.mock(EventLogService.class),
                Mockito.mock(InteractionService.class),
                Mockito.mock(QueueSnapshotService.class)
        );

        DjLounge lounge = DjLounge.builder()
                .id(LOUNGE_ID)
                .hostUserId(host.id())
                .inviteCode("TEST")
                .vibeProfile("Test room")
                .status("LIVE")
                .bpmTolerancePct(8)
                .soundclashEnabled(true)
                .aiVerbosity("normal")
                .maxParticipants(50)
                .createdAt(0)
                .build();

        Map<String, String> roles = new LinkedHashMap<>();
        roles.put(listener.id(), "LISTENER");
        roles.put(coDj.id(), "CO_DJ");

        room = new RoomState(lounge, catalog.get("t1"), List.of(), roles, Map.of(), host.displayName());
    }

    @Test
    @DisplayName("adding tracks appends with stable 1000-step positions and bumps the version")
    void addTrackAppends() {
        LoungeDtos.LoungeState first = queueService.addTrack(room, listener, "t2").block();
        LoungeDtos.LoungeState second = queueService.addTrack(room, listener, "t3").block();

        assertThat(first).isNotNull();
        assertThat(first.queue()).extracting(LoungeDtos.QueueItemView::trackId).containsExactly("t2");
        assertThat(second.queue()).extracting(LoungeDtos.QueueItemView::position).containsExactly(1000L, 2000L);
        assertThat(room.version()).isEqualTo(2);
    }

    @Test
    @DisplayName("duplicate queue entries and the currently playing track are rejected")
    void duplicateAndPlayingGuards() {
        queueService.addTrack(room, listener, "t2").block();

        assertThatThrownBy(() -> queueService.addTrack(room, listener, "t2").block())
                .isInstanceOfSatisfying(ApiException.class,
                        ex -> assertThat(ex.getCode()).isEqualTo("already_queued"));
        assertThatThrownBy(() -> queueService.addTrack(room, listener, "t1").block())
                .isInstanceOfSatisfying(ApiException.class,
                        ex -> assertThat(ex.getCode()).isEqualTo("already_playing"));
    }

    @Test
    @DisplayName("votes reorder the queue by vote count, then by original position")
    void votesReorderQueue() {
        queueService.addTrack(room, host, "t2").block();
        queueService.addTrack(room, host, "t3").block();
        queueService.addTrack(room, host, "t4").block();

        queueService.vote(room, listener, "t4");
        LoungeDtos.LoungeState afterFirst = queueService.vote(room, listener, "t3");

        assertThat(afterFirst.queue()).extracting(LoungeDtos.QueueItemView::trackId)
                .startsWith("t4", "t3");
        assertThat(afterFirst.queue()).extracting(LoungeDtos.QueueItemView::voteCount)
                .containsExactly(1, 1, 0);
    }

    @Test
    @DisplayName("promote moves a track to the front and renumbers positions")
    void promoteMovesToFront() {
        queueService.addTrack(room, host, "t2").block();
        queueService.addTrack(room, host, "t3").block();
        queueService.addTrack(room, host, "t4").block();

        LoungeDtos.LoungeState state = queueService.promote(room, coDj, "t4");

        assertThat(state.queue()).extracting(LoungeDtos.QueueItemView::trackId)
                .containsExactly("t4", "t2", "t3");
        assertThat(state.queue()).extracting(LoungeDtos.QueueItemView::position)
                .containsExactly(1000L, 2000L, 3000L);
    }

    @Test
    @DisplayName("remove deletes the item and clears its votes")
    void removeDeletesItem() {
        queueService.addTrack(room, host, "t2").block();
        queueService.vote(room, listener, "t2");

        LoungeDtos.LoungeState state = queueService.remove(room, coDj, "t2");

        assertThat(state.queue()).isEmpty();
        assertThat(room.votesFor("t2")).isEmpty();
    }

    @Test
    @DisplayName("listeners cannot promote, remove, or mutate the queue after the host locks it")
    void controlAndLockEnforcement() {
        queueService.addTrack(room, host, "t2").block();

        assertThatThrownBy(() -> queueService.promote(room, listener, "t2"))
                .isInstanceOf(ApiException.class)
                .hasMessageContaining("Host or a Co-DJ");
        assertThatThrownBy(() -> queueService.remove(room, listener, "t2"))
                .isInstanceOf(ApiException.class)
                .hasMessageContaining("Host or a Co-DJ");

        room.lounge().setLocked(true);
        assertThatThrownBy(() -> queueService.addTrack(room, listener, "t3").block())
                .isInstanceOfSatisfying(ApiException.class,
                        ex -> assertThat(ex.getCode()).isEqualTo("forbidden"));
        // Hosts keep control while the queue is locked.
        assertThat(queueService.addTrack(room, host, "t3").block()).isNotNull();
    }

    @Test
    @DisplayName("non-members cannot mutate the queue")
    void nonMembersAreRejected() {
        assertThatThrownBy(() -> queueService.addTrack(room, outsider, "t2").block())
                .isInstanceOf(ApiException.class)
                .hasMessageContaining("Join this lounge");
        assertThatThrownBy(() -> queueService.vote(room, outsider, "t2"))
                .isInstanceOf(ApiException.class)
                .hasMessageContaining("Join this lounge");
    }

    @Test
    @DisplayName("concurrent votes from many members keep the queue consistent")
    void concurrentVotesStayConsistent() throws Exception {
        for (int i = 2; i <= 9; i++) {
            queueService.addTrack(room, host, "t" + i).block();
        }

        int voterCount = 12;
        for (int i = 0; i < voterCount; i++) {
            room.setMemberRole("u_voter" + i, "LISTENER");
        }

        ExecutorService pool = Executors.newFixedThreadPool(voterCount);
        CountDownLatch start = new CountDownLatch(1);
        List<Future<?>> futures = new ArrayList<>();
        try {
            for (int i = 0; i < voterCount; i++) {
                AuthUser voter = new AuthUser("u_voter" + i, "voter" + i + "@test.local", "Voter " + i, "LISTENER");
                futures.add(pool.submit(() -> {
                    start.await();
                    for (int track = 2; track <= 9; track++) {
                        queueService.vote(room, voter, "t" + track);
                    }
                    return null;
                }));
            }
            start.countDown();
            for (Future<?> future : futures) {
                future.get(15, TimeUnit.SECONDS);
            }
        } finally {
            pool.shutdownNow();
        }

        List<RoomState.QueueItem> items = room.queue();
        assertThat(items).hasSize(8);
        assertThat(items).extracting(RoomState.QueueItem::position)
                .doesNotHaveDuplicates()
                .containsExactly(1000L, 2000L, 3000L, 4000L, 5000L, 6000L, 7000L, 8000L);
        assertThat(items).allSatisfy(item -> assertThat(item.voteCount()).isEqualTo(voterCount));
        assertThat(room.version()).isEqualTo(8L + (long) voterCount * 8);
    }
}
