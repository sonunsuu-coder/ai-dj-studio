package com.spotify.aidj.service;

import com.spotify.aidj.dto.AnalyticsDtos;
import com.spotify.aidj.repository.InteractionRepository;
import com.spotify.aidj.repository.TrackRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Mono;

import java.util.List;

@Service
@RequiredArgsConstructor
public class RecommendationService {

    private final RecommendationEngine engine;
    private final TrackRepository trackRepository;
    private final InteractionRepository interactionRepository;
    private final TrackService trackService;
    private final PersistenceBuffer persistenceBuffer;

    public Mono<List<AnalyticsDtos.RecommendationView>> recommend(String userId, int limit) {
        return persistenceBuffer.flushNow()
                .onErrorResume(error -> Mono.empty())
                .then(Mono.zip(
                        trackRepository.findAllByOrderByCreatedAtAsc().collectList(),
                        interactionRepository.findAll().collectList()))
                .map(tuple -> engine.recommend(userId, tuple.getT1(), tuple.getT2(), Math.max(1, limit))
                        .stream()
                        .map(scored -> new AnalyticsDtos.RecommendationView(
                                trackService.toSummary(scored.track()),
                                scored.score(),
                                scored.contentScore(),
                                scored.collaborativeScore(),
                                scored.reason()))
                        .toList());
    }

    public Mono<AnalyticsDtos.TasteProfile> taste(String userId) {
        return persistenceBuffer.flushNow()
                .onErrorResume(error -> Mono.empty())
                .then(Mono.zip(
                        trackRepository.findAllByOrderByCreatedAtAsc().collectList(),
                        interactionRepository.findAll().collectList()))
                .map(tuple -> {
                    RecommendationEngine.Taste taste = engine.taste(userId, tuple.getT1(), tuple.getT2());
                    return new AnalyticsDtos.TasteProfile(
                            taste.averageBpm(), taste.minBpm(), taste.maxBpm(), taste.preferredKeys(),
                            taste.averageEnergy(), taste.averageValence(), taste.topGenres(),
                            taste.tracksPlayed());
                });
    }
}
