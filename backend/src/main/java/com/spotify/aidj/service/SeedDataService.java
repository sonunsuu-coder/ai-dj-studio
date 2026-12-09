package com.spotify.aidj.service;

import com.spotify.aidj.config.AppProperties;
import com.spotify.aidj.domain.ChatMessage;
import com.spotify.aidj.domain.DjLounge;
import com.spotify.aidj.domain.Interaction;
import com.spotify.aidj.domain.LoungeMember;
import com.spotify.aidj.domain.QueueEntry;
import com.spotify.aidj.domain.QueueEvent;
import com.spotify.aidj.domain.Track;
import com.spotify.aidj.domain.TrackTimelineEvent;
import com.spotify.aidj.domain.User;
import com.spotify.aidj.repository.ChatMessageRepository;
import com.spotify.aidj.repository.DjLoungeRepository;
import com.spotify.aidj.repository.InteractionRepository;
import com.spotify.aidj.repository.LoungeMemberRepository;
import com.spotify.aidj.repository.QueueEntryRepository;
import com.spotify.aidj.repository.QueueEventRepository;
import com.spotify.aidj.repository.TrackRepository;
import com.spotify.aidj.repository.TrackTimelineEventRepository;
import com.spotify.aidj.repository.UserRepository;
import com.spotify.aidj.room.LoungeStatus;
import com.spotify.aidj.security.Roles;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;

/**
 * Idempotent demo seed: fictional users, eight synthetic tracks with authored metadata, a
 * ready-to-start lounge (invite code SP-DEMO), chat history, queue events, and interactions.
 * Runs only when the tracks table is empty. Credentials are dev-only and documented in README.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class SeedDataService implements ApplicationRunner {

    public static final String DEMO_INVITE_CODE = "SP-DEMO";
    public static final String DEMO_LOUNGE_ID = "lg_demo";
    public static final String ADMIN_EMAIL = "admin@aidj.local";
    public static final String ADMIN_PASSWORD = "Admin123!";
    public static final String DEMO_PASSWORD = "Password123!";

    private final UserRepository userRepository;
    private final TrackRepository trackRepository;
    private final TrackTimelineEventRepository timelineRepository;
    private final InteractionRepository interactionRepository;
    private final DjLoungeRepository loungeRepository;
    private final LoungeMemberRepository memberRepository;
    private final QueueEntryRepository queueEntryRepository;
    private final QueueEventRepository eventRepository;
    private final ChatMessageRepository chatMessageRepository;
    private final PasswordEncoder passwordEncoder;
    private final SentimentService sentimentService;
    private final MediaService mediaService;
    private final AppProperties properties;

    @Override
    public void run(ApplicationArguments args) {
        if (!properties.getSeed().isEnabled()) {
            log.info("Demo seed disabled via SEED_ENABLED=false");
            return;
        }
        try {
            seed().block(Duration.ofMinutes(3));
        } catch (Exception ex) {
            log.error("Demo seed failed; the API will start with an empty catalog", ex);
        }
    }

    private Mono<Void> seed() {
        return trackRepository.count().flatMap(count -> {
            if (count > 0) {
                log.info("Demo seed skipped: {} track(s) already present", count);
                return Mono.empty();
            }
            return seedAll();
        });
    }

    private Mono<Void> seedAll() {
        long now = System.currentTimeMillis();
        List<User> users = users(now);
        List<Track> tracks = tracks(now);
        return Flux.fromIterable(users)
                .concatMap(userRepository::save)
                .thenMany(Flux.fromIterable(tracks).concatMap(trackRepository::save))
                .collectList()
                .flatMap(savedTracks -> timelineRepository.saveAll(timelineEvents(savedTracks)).then()
                        .then(interactionRepository.saveAll(interactions(users, savedTracks, now)).then())
                        .then(seedDemoLounge(users, savedTracks, now))
                        .then(Flux.fromIterable(savedTracks)
                                .concatMap(mediaService::ensureTrackAudio)
                                .then())
                        .doOnSuccess(ignored -> log.info(
                                "Demo seed complete: {} users, {} tracks, lounge {} (invite {})",
                                users.size(), savedTracks.size(), DEMO_LOUNGE_ID, DEMO_INVITE_CODE)));
    }

    private List<User> users(long now) {
        List<User> users = new ArrayList<>();
        users.add(user("u_admin", ADMIN_EMAIL, "Nova Admin", Roles.ADMIN, ADMIN_PASSWORD, now));
        users.add(user("u_host", "host@aidj.local", "DJ Vega", Roles.HOST, DEMO_PASSWORD, now));
        users.add(user("u_codj", "codj@aidj.local", "Kai Pulse", Roles.CO_DJ, DEMO_PASSWORD, now));
        String[] names = {"Mina", "Theo", "Rae", "Jules", "Obi"};
        for (int i = 0; i < names.length; i++) {
            users.add(user("u_l" + (i + 1), "listener" + (i + 1) + "@aidj.local",
                    names[i], Roles.LISTENER, DEMO_PASSWORD, now));
        }
        return users;
    }

    private User user(String id, String email, String displayName, String role, String password, long now) {
        return User.builder()
                .id(id)
                .email(email)
                .displayName(displayName)
                .passwordHash(passwordEncoder.encode(password))
                .role(role)
                .createdAt(now)
                .build();
    }

    private List<Track> tracks(long now) {
        List<Track> tracks = new ArrayList<>();
        tracks.add(track("t_neon", "Neon Skyline", "Aurora Circuit", 48, 124, "8A", 0.78, 0.72,
                "Melodic House", now));
        tracks.add(track("t_concrete", "Concrete Bloom", "Static Garden", 48, 128, "8A", 0.82, 0.55,
                "Tech House", now));
        tracks.add(track("t_transit", "Midnight Transit", "Lumen Field", 52, 122, "9A", 0.72, 0.61,
                "Deep House", now));
        tracks.add(track("t_glass", "Glass Horizon", "Aurora Circuit", 50, 120, "8B", 0.55, 0.80,
                "Progressive House", now));
        tracks.add(track("t_voltage", "Voltage Bloom", "Static Garden", 46, 126, "7A", 0.90, 0.48,
                "Techno", now));
        tracks.add(track("t_orbit", "Slow Orbit", "Lumen Field", 56, 62, "8A", 0.40, 0.66,
                "Downtempo", now));
        tracks.add(track("t_chrome", "Chrome Mirage", "Neon District", 48, 132, "8B", 0.88, 0.70,
                "Trance", now));
        tracks.add(track("t_paper", "Paper Satellites", "Neon District", 60, 118, "10A", 0.35, 0.58,
                "Ambient", now));
        return tracks;
    }

    private Track track(String id, String title, String artist, int duration, double bpm,
                        String camelot, double energy, double valence, String genre, long now) {
        return Track.builder()
                .id(id)
                .title(title)
                .artist(artist)
                .durationSeconds(duration)
                .audioAssetUrl("/media/tracks/" + id + ".wav")
                .bpm(bpm)
                .camelotKey(camelot)
                .energy(energy)
                .valence(valence)
                .genre(genre)
                .createdAt(now)
                .build();
    }

    private List<TrackTimelineEvent> timelineEvents(List<Track> tracks) {
        List<TrackTimelineEvent> events = new ArrayList<>();
        events.add(event("t_neon", 0, "artist_bio",
                "Aurora Circuit are a fictional Rotterdam duo who build melodic house from modular synths "
                        + "and field recordings. Their stated aim is to make airports sound romantic.",
                "press-kit:aurora-circuit"));
        events.add(event("t_neon", 14, "sample_credit",
                "The main hook replays a chord stab from the fictional 1983 library record 'Glass City' by "
                        + "Metro Tape Unit; the interpolation is cleared for this demo.",
                "liner-notes:neon-skyline"));
        events.add(event("t_neon", 32, "trivia",
                "The arpeggio follows the runway lights Aurora Circuit saw on a night flight into Lisbon.",
                "interview:aurora-circuit-2025"));

        events.add(event("t_concrete", 0, "artist_bio",
                "Static Garden is a fictional Berlin producer known for recording household objects and "
                        + "turning them into club tools.",
                "press-kit:static-garden"));
        events.add(event("t_concrete", 12, "sample_credit",
                "The vocal chop is a one-take performance by session singer Imani Vale, recorded at "
                        + "Studio Kade in fictional Kreuzberg.",
                "liner-notes:concrete-bloom"));
        events.add(event("t_concrete", 30, "trivia",
                "The kick began as a concrete-mixer thump, pitched down fourteen semitones.",
                "behind-the-track:concrete-bloom"));

        events.add(event("t_transit", 0, "artist_bio",
                "Lumen Field is a fictional deep-house alias of two transit planners who sample the sounds "
                        + "of late-night public transport.",
                "press-kit:lumen-field"));
        events.add(event("t_transit", 18, "sample_credit",
                "The Rhodes chord is a replayed interpolation of 'Last Platform' by the fictional jazz trio "
                        + "Blue Hour.",
                "liner-notes:midnight-transit"));
        events.add(event("t_transit", 36, "trivia",
                "The subway announcement that opens the track was recorded on the last train of the night.",
                "interview:lumen-field-2024"));

        events.add(event("t_glass", 0, "artist_bio",
                "Aurora Circuit's quieter alias, used for progressive-house tracks built around long, slow "
                        + "chord changes.",
                "press-kit:aurora-circuit"));
        events.add(event("t_glass", 8, "sample_credit",
                "The glassy pad replays a four-note phrase from 'Rain Window' by the fictional ambient duo "
                        + "Soft Static; the interpolation is cleared for this demo.",
                "liner-notes:glass-horizon"));
        events.add(event("t_glass", 20, "trivia",
                "The breakdown was written after a sunrise set was rained out; the chords are meant to sound "
                        + "like the sky clearing.",
                "interview:aurora-circuit-2025"));
        events.add(event("t_glass", 42, "glossary",
                "A relative-key move keeps the same Camelot number and flips the letter — 8A to 8B, for example.",
                "reference:camelot-wheel"));

        events.add(event("t_voltage", 0, "artist_bio",
                "Static Garden's harder alias, focused on acid lines and warehouse-sized kick drums.",
                "press-kit:static-garden"));
        events.add(event("t_voltage", 16, "trivia",
                "The acid line was performed on a modified 303 clone with a faulty cutoff knob, then printed "
                        + "in one take.",
                "behind-the-track:voltage-bloom"));
        events.add(event("t_voltage", 34, "sample_credit",
                "The crowd noise is from a fictional warehouse party in Ghent and is cleared for this demo.",
                "liner-notes:voltage-bloom"));

        events.add(event("t_orbit", 0, "artist_bio",
                "Lumen Field's ambient project, built from tape loops and slow-motion field recordings.",
                "press-kit:lumen-field"));
        events.add(event("t_orbit", 12, "sample_credit",
                "The main tape loop is a cleared fragment of 'Orbital Sleep' by the fictional collective "
                        + "Quiet Engine, pitched down a fifth.",
                "liner-notes:slow-orbit"));
        events.add(event("t_orbit", 24, "trivia",
                "At 62 BPM the track is designed as a half-time bridge from 124 BPM house — exactly half "
                        + "speed, so a DJ can drop it without breaking the groove.",
                "interview:lumen-field-2024"));
        events.add(event("t_orbit", 44, "glossary",
                "Half-time means the perceived pulse is half the current tempo; the Camelot key must still "
                        + "match or be adjacent.",
                "reference:tempo-relations"));

        events.add(event("t_chrome", 0, "artist_bio",
                "Neon District is a fictional trance act that scores laser-tag arenas and abandoned shopping "
                        + "malls.",
                "press-kit:neon-district"));
        events.add(event("t_chrome", 18, "sample_credit",
                "The supersaw lead references 'Chrome Rain' by the fictional act Night Service.",
                "liner-notes:chrome-mirage"));
        events.add(event("t_chrome", 38, "trivia",
                "Neon District wrote the track for a laser-tag arena soundtrack that was never released.",
                "interview:neon-district-2025"));

        events.add(event("t_paper", 0, "artist_bio",
                "Paper Satellites is the ambient side project of Neon District, made from weather-balloon "
                        + "telemetry and tape hiss.",
                "press-kit:neon-district"));
        events.add(event("t_paper", 18, "sample_credit",
                "The telemetry tone is original synthesis, not a sample; the only credited source is the "
                        + "fictional weather-balloon archive 'Sky Ledger', used with permission.",
                "liner-notes:paper-satellites"));
        events.add(event("t_paper", 26, "trivia",
                "The field recording is a weather balloon telemetry signal slowed by 800 percent.",
                "behind-the-track:paper-satellites"));
        events.add(event("t_paper", 46, "glossary",
                "Camelot keys 10A and 8A are two steps apart on the wheel; this track is intentionally a "
                        + "clash with 8A to demonstrate the hard rule.",
                "reference:camelot-wheel"));
        return events;
    }

    private TrackTimelineEvent event(String trackId, int ts, String type, String text, String sourceRef) {
        return TrackTimelineEvent.builder()
                .id("evt_" + trackId + "_" + ts)
                .trackId(trackId)
                .tsSeconds(ts)
                .eventType(type)
                .textContent(text)
                .sourceRef(sourceRef)
                .build();
    }

    private List<Interaction> interactions(List<User> users, List<Track> tracks, long now) {
        List<Interaction> interactions = new ArrayList<>();
        Random random = new Random(20260101L);
        List<User> listeners = users.stream()
                .filter(user -> !Roles.ADMIN.equals(user.getRole()))
                .toList();
        for (int u = 0; u < listeners.size(); u++) {
            User user = listeners.get(u);
            List<Track> shuffled = new ArrayList<>(tracks);
            java.util.Collections.shuffle(shuffled, new Random(1000L + u));
            int preferred = 3 + (u % 2);
            for (int t = 0; t < shuffled.size(); t++) {
                Track track = shuffled.get(t);
                boolean liked = t < preferred;
                boolean played = liked || random.nextDouble() < 0.35;
                if (!played) {
                    continue;
                }
                int playedSeconds = liked
                        ? Math.max(1, track.getDurationSeconds() - random.nextInt(5))
                        : 8 + random.nextInt(Math.max(9, track.getDurationSeconds() / 2));
                boolean completed = playedSeconds >= track.getDurationSeconds() * 0.8;
                interactions.add(Interaction.builder()
                        .id("ix_seed_" + user.getId() + "_" + track.getId())
                        .userId(user.getId())
                        .trackId(track.getId())
                        .loungeId(DEMO_LOUNGE_ID)
                        .playedSeconds(playedSeconds)
                        .completed(completed)
                        .liked(liked)
                        .createdAt(now - Duration.ofDays(2L + u).toMillis() + t * 60_000L)
                        .build());
            }
        }
        return interactions;
    }

    private Mono<Void> seedDemoLounge(List<User> users, List<Track> tracks, long now) {
        long created = now - Duration.ofHours(2).toMillis();
        DjLounge lounge = DjLounge.builder()
                .id(DEMO_LOUNGE_ID)
                .hostUserId("u_host")
                .inviteCode(DEMO_INVITE_CODE)
                .vibeProfile("Sunrise rooftop")
                .currentTrackId("t_neon")
                .currentTrackStartedAt(0)
                .status(LoungeStatus.SCHEDULED)
                .bpmTolerancePct(8.0)
                .soundclashEnabled(true)
                .aiVerbosity("normal")
                .maxParticipants(50)
                .peakParticipants(3)
                .locked(false)
                .autoDj(true)
                .hostDisconnected(false)
                .createdAt(created)
                .endedAt(null)
                .build();

        List<LoungeMember> members = List.of(
                member("lm_seed_host", "u_host", Roles.HOST, created),
                member("lm_seed_codj", "u_codj", Roles.CO_DJ, created + 60_000L),
                member("lm_seed_l1", "u_l1", Roles.LISTENER, created + 120_000L),
                member("lm_seed_l2", "u_l2", Roles.LISTENER, created + 180_000L)
        );

        List<QueueEntry> queue = List.of(
                queueEntry("qu_seed_1", "t_concrete", 1000, created + 300_000L),
                queueEntry("qu_seed_2", "t_transit", 2000, created + 360_000L),
                queueEntry("qu_seed_3", "t_glass", 3000, created + 420_000L),
                queueEntry("qu_seed_4", "t_orbit", 4000, created + 480_000L)
        );

        List<QueueEvent> events = List.of(
                queueEvent("qe_seed_1", "u_host", "lounge_created",
                        "{\"seedTrackId\":\"t_neon\",\"vibe\":\"Sunrise rooftop\"}", created),
                queueEvent("qe_seed_2", "u_host", "queue_add", "{\"trackId\":\"t_concrete\"}", created + 300_000L),
                queueEvent("qe_seed_3", "u_codj", "queue_add", "{\"trackId\":\"t_transit\"}", created + 360_000L),
                queueEvent("qe_seed_4", "u_l1", "queue_add", "{\"trackId\":\"t_glass\"}", created + 420_000L),
                queueEvent("qe_seed_5", "u_l2", "queue_add", "{\"trackId\":\"t_orbit\"}", created + 480_000L),
                queueEvent("qe_seed_6", "u_l1", "ai_question",
                        "{\"question\":\"What sample is in Neon Skyline?\",\"trackId\":\"t_neon\",\"grounded\":true}",
                        created + 900_000L),
                queueEvent("qe_seed_7", "u_host", "presence_join", "{\"participantCount\":3}", created + 120_000L)
        );

        List<ChatMessage> chats = new ArrayList<>();
        chats.add(chat("msg_seed_1", "u_l1", "This rooftop vibe is unreal", 5, created + 1_200_000L));
        chats.add(chat("msg_seed_2", "u_l2", "That bassline is so warm", 12, created + 1_320_000L));
        chats.add(chat("msg_seed_3", "u_codj", "The transition was smooth as silk", 20, created + 1_500_000L));
        chats.add(chat("msg_seed_4", "u_l1", "I'm not feeling this one", 28, created + 1_800_000L));
        chats.add(chat("msg_seed_5", "u_l2", "More cowbell please", 35, created + 2_100_000L));
        chats.add(chat("msg_seed_6", "u_host",
                "Welcome in — request something from the crate and the AI DJ will read the room.",
                40, created + 2_400_000L));

        return loungeRepository.save(lounge)
                .then(memberRepository.saveAll(members).then())
                .then(queueEntryRepository.saveAll(queue).then())
                .then(eventRepository.saveAll(events).then())
                .then(chatMessageRepository.saveAll(chats).then());
    }

    private LoungeMember member(String id, String userId, String role, long joinedAt) {
        return LoungeMember.builder()
                .id(id)
                .loungeId(DEMO_LOUNGE_ID)
                .userId(userId)
                .role(role)
                .active(true)
                .joinedAt(joinedAt)
                .build();
    }

    private QueueEntry queueEntry(String id, String trackId, long position, long createdAt) {
        return QueueEntry.builder()
                .id(id)
                .loungeId(DEMO_LOUNGE_ID)
                .trackId(trackId)
                .queuePosition(position)
                .voteCount(0)
                .addedByUserId("u_host")
                .createdAt(createdAt)
                .build();
    }

    private QueueEvent queueEvent(String id, String userId, String type, String payload, long createdAt) {
        return QueueEvent.builder()
                .id(id)
                .loungeId(DEMO_LOUNGE_ID)
                .userId(userId)
                .eventType(type)
                .payloadJson(payload)
                .createdAt(createdAt)
                .build();
    }

    private ChatMessage chat(String id, String userId, String body, double tsSeconds, long createdAt) {
        SentimentService.SentimentResult sentiment = sentimentService.score(body);
        return ChatMessage.builder()
                .id(id)
                .loungeId(DEMO_LOUNGE_ID)
                .userId(userId)
                .msgType("chat")
                .body(body)
                .sentimentScore(sentiment.score())
                .sentimentBucket(sentiment.bucket())
                .tsSeconds(tsSeconds)
                .createdAt(createdAt)
                .build();
    }
}
