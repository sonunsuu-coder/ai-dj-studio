package com.spotify.aidj.service;

import com.spotify.aidj.domain.Track;
import com.spotify.aidj.domain.TrackTimelineEvent;
import com.spotify.aidj.dto.AiDtos;
import com.spotify.aidj.repository.TrackTimelineEventRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Mono;

import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Retrieval-augmented, citation-first generation over authored track metadata.
 *
 * Every answer/transition is built only from retrieved timeline entries (or the track's
 * acoustic profile). If retrieval finds nothing relevant, the answer explicitly declines.
 * This keeps the feature explainable and prevents fabricated track lore.
 */
@Service
@RequiredArgsConstructor
public class RagService {

    private static final Pattern WORD = Pattern.compile("[a-z0-9']+");
    private static final Set<String> STOPWORDS = Set.of(
            "the", "a", "an", "this", "that", "these", "those", "is", "are", "was", "were",
            "what", "whats", "where", "wheres", "who", "whos", "when", "why", "how", "tell",
            "me", "about", "of", "for", "from", "to", "in", "on", "at", "and", "or", "it",
            "its", "be", "been", "being", "do", "does", "did", "can", "could", "would",
            "should", "i", "you", "we", "they", "he", "she", "my", "your", "our", "their",
            "with", "by", "as", "any", "some", "there", "here", "please", "know", "think",
            "track", "song", "music", "currently", "playing", "dj"
    );

    private final TrackTimelineEventRepository timelineRepository;

    public Mono<AiDtos.AskResponse> answer(Track track, String question) {
        return timelineRepository.findByTrackIdOrderByTsSecondsAsc(track.getId())
                .collectList()
                .map(events -> buildAnswer(track, question, events));
    }

    public Mono<TransitionScript> transition(Track current, Track next, AiDtos.MatchReason reason,
                                             double sentimentScore, String vibeProfile) {
        return timelineRepository.findByTrackIdOrderByTsSecondsAsc(next.getId())
                .collectList()
                .map(events -> buildTransition(current, next, reason, sentimentScore, vibeProfile, events));
    }

    private AiDtos.AskResponse buildAnswer(Track track, String question, List<TrackTimelineEvent> events) {
        String lower = question.toLowerCase(Locale.ROOT);
        List<AiDtos.Citation> citations = new ArrayList<>();

        if (mentionsAcoustic(lower)) {
            citations.add(new AiDtos.Citation(
                    "track:" + track.getId() + ":acoustic",
                    0,
                    "acoustic_profile",
                    "BPM " + format(track.getBpm()) + ", Camelot key " + track.getCamelotKey()
                            + ", energy " + format(track.getEnergy()) + ", valence " + format(track.getValence()) + ".",
                    "track:" + track.getId()
            ));
        }

        citations.addAll(retrieve(events, lower, 3));

        if (citations.isEmpty()) {
            return new AiDtos.AskResponse(
                    "I can only answer from the indexed metadata for \"" + track.getTitle()
                            + "\", and I couldn't find a matching entry. Try asking about its sample credits, "
                            + "artist bio, trivia, BPM, or Camelot key.",
                    false,
                    List.of(),
                    track.getId(),
                    Instant.now().toString()
            );
        }

        StringBuilder answer = new StringBuilder();
        answer.append("According to the indexed metadata for \"").append(track.getTitle())
                .append("\" by ").append(track.getArtist()).append(": ");
        for (int i = 0; i < citations.size(); i++) {
            if (i > 0) {
                answer.append(" ");
            }
            answer.append(citations.get(i).text());
        }
        return new AiDtos.AskResponse(
                answer.toString(),
                true,
                citations,
                track.getId(),
                Instant.now().toString()
        );
    }

    private TransitionScript buildTransition(Track current, Track next, AiDtos.MatchReason reason,
                                             double sentimentScore, String vibeProfile,
                                             List<TrackTimelineEvent> events) {
        TrackTimelineEvent fact = pickTransitionFact(events);
        List<AiDtos.Citation> citations = new ArrayList<>();
        List<String> sourceIds = new ArrayList<>();
        if (fact != null) {
            AiDtos.Citation citation = toCitation(fact);
            citations.add(citation);
            sourceIds.add(fact.getId());
        }

        String relation = reason.camelotRelation();
        String opener;
        if ("same".equals(relation)) {
            opener = "No brakes — " + next.getTitle() + " sits in the same " + next.getCamelotKey()
                    + " pocket at " + format(next.getBpm()) + " BPM";
        } else if ("relative".equals(relation)) {
            opener = "Opening the harmonic door from " + current.getCamelotKey() + " to the relative "
                    + next.getCamelotKey() + " — " + next.getTitle() + " at " + format(next.getBpm()) + " BPM";
        } else {
            opener = "Walking one step around the Camelot wheel from " + current.getCamelotKey()
                    + " to " + next.getCamelotKey() + " — " + next.getTitle() + " at "
                    + format(next.getBpm()) + " BPM";
        }

        String tempo;
        if ("half_time".equals(reason.tempoRelation())) {
            tempo = "a clean half-time pull-back";
        } else if ("double_time".equals(reason.tempoRelation())) {
            tempo = "a clean double-time lift";
        } else {
            tempo = format(Math.abs(reason.bpmDeltaPct())) + "% tempo shift";
        }
        String sentimentPhrase = sentimentScore > 0.2
                ? "The room is leaning positive, so the energy fit of " + format(reason.energyFit()) + " keeps the lift going."
                : sentimentScore < -0.2
                ? "The room is cooling, so the energy fit of " + format(reason.energyFit()) + " gives it some air."
                : "The room is steady; the energy fit is " + format(reason.energyFit()) + ".";

        StringBuilder script = new StringBuilder(opener)
                .append(" (").append(tempo).append("). ")
                .append(sentimentPhrase);
        if (fact != null) {
            script.append(" ").append(fact.getTextContent());
        } else {
            script.append(" No additional lore is indexed for this track, so I'm keeping the call purely acoustic.");
        }
        if (vibeProfile != null && !vibeProfile.isBlank()) {
            script.append(" Holding the \"").append(vibeProfile).append("\" thread.");
        }

        return new TransitionScript(script.toString(), sourceIds, citations);
    }

    private List<AiDtos.Citation> retrieve(List<TrackTimelineEvent> events, String question, int limit) {
        Set<String> questionTokens = tokens(question);
        boolean wantsSample = question.contains("sample") || question.contains("sampled")
                || question.contains("origin") || question.contains("chop") || question.contains("record");
        boolean wantsArtist = question.contains("artist") || question.contains("producer")
                || question.contains("bio") || question.contains("who made") || question.contains("who produced");
        boolean wantsTrivia = question.contains("trivia") || question.contains("fact") || question.contains("story")
                || question.contains("written") || question.contains("recorded") || question.contains("inspiration");

        record Scored(TrackTimelineEvent event, double score) {
        }

        List<Scored> scored = new ArrayList<>();
        for (TrackTimelineEvent event : events) {
            double score = 0;
            Set<String> eventTokens = tokens(event.getTextContent());
            for (String token : questionTokens) {
                if (eventTokens.contains(token)) {
                    score += 1.0;
                }
            }
            String type = event.getEventType() == null ? "" : event.getEventType();
            if (wantsSample && "sample_credit".equals(type)) {
                score += 3.0;
            }
            if (wantsArtist && "artist_bio".equals(type)) {
                score += 3.0;
            }
            if (wantsTrivia && "trivia".equals(type)) {
                score += 2.0;
            }
            if (question.contains("sample") && "trivia".equals(type) && event.getTextContent().toLowerCase(Locale.ROOT).contains("sample")) {
                score += 1.0;
            }
            if (score > 0) {
                scored.add(new Scored(event, score));
            }
        }
        scored.sort(Comparator.comparingDouble(Scored::score).reversed()
                .thenComparing(sc -> sc.event().getTsSeconds()));
        List<AiDtos.Citation> citations = new ArrayList<>();
        for (Scored item : scored) {
            if (citations.size() >= limit) {
                break;
            }
            citations.add(toCitation(item.event()));
        }
        return citations;
    }

    private TrackTimelineEvent pickTransitionFact(List<TrackTimelineEvent> events) {
        for (String preferred : List.of("sample_credit", "trivia", "artist_bio")) {
            for (TrackTimelineEvent event : events) {
                if (preferred.equals(event.getEventType()) && event.getTextContent() != null
                        && !event.getTextContent().isBlank()) {
                    return event;
                }
            }
        }
        return null;
    }

    private AiDtos.Citation toCitation(TrackTimelineEvent event) {
        return new AiDtos.Citation(
                event.getId(),
                event.getTsSeconds(),
                event.getEventType(),
                event.getTextContent(),
                event.getSourceRef()
        );
    }

    private boolean mentionsAcoustic(String lower) {
        return lower.contains("bpm") || lower.contains("tempo") || lower.contains("key")
                || lower.contains("camelot") || lower.contains("energy") || lower.contains("valence");
    }

    private Set<String> tokens(String text) {
        Set<String> tokens = new LinkedHashSet<>();
        Matcher matcher = WORD.matcher(text.toLowerCase(Locale.ROOT));
        while (matcher.find()) {
            String token = matcher.group();
            if (token.length() > 1 && !STOPWORDS.contains(token)) {
                tokens.add(token);
            }
        }
        return tokens;
    }

    private static String format(double value) {
        return String.format(Locale.ROOT, "%.2f", value);
    }

    public record TransitionScript(String text, List<String> sourceEvents, List<AiDtos.Citation> citations) {
    }
}
