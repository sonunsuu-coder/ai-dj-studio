package com.spotify.aidj.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.spotify.aidj.domain.ChatMessage;
import com.spotify.aidj.domain.DjLounge;
import com.spotify.aidj.domain.LoungeMember;
import com.spotify.aidj.domain.QueueEvent;
import com.spotify.aidj.dto.AnalyticsDtos;
import com.spotify.aidj.dto.AuthDtos;
import com.spotify.aidj.dto.LoungeDtos;
import com.spotify.aidj.exception.ApiException;
import com.spotify.aidj.repository.ChatMessageRepository;
import com.spotify.aidj.repository.DjLoungeRepository;
import com.spotify.aidj.repository.LoungeMemberRepository;
import com.spotify.aidj.repository.QueueEventRepository;
import com.spotify.aidj.room.LoungeStatus;
import com.spotify.aidj.security.AuthUser;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

@Slf4j
@Service
@RequiredArgsConstructor
public class AnalyticsService {

    private final DjLoungeRepository loungeRepository;
    private final LoungeMemberRepository memberRepository;
    private final QueueEventRepository eventRepository;
    private final ChatMessageRepository chatMessageRepository;
    private final ObjectMapper objectMapper;
    private final PersistenceBuffer persistenceBuffer;
    private final LoungeService loungeService;
    private final RecommendationService recommendationService;
    private final AuthService authService;

    public Mono<AnalyticsDtos.SessionAnalytics> sessionAnalytics(String loungeId) {
        return persistenceBuffer.flushNow()
                .onErrorResume(error -> Mono.empty())
                .then(Mono.zip(
                        loungeRepository.findById(loungeId)
                                .switchIfEmpty(Mono.error(ApiException.notFound("lounge_not_found", "Lounge not found"))),
                        eventRepository.findByLoungeIdOrderByCreatedAtAsc(loungeId).collectList(),
                        chatMessageRepository.findByLoungeIdOrderByCreatedAtAsc(loungeId).collectList()))
                .map(tuple -> buildAnalytics(tuple.getT1(), tuple.getT2(), tuple.getT3()));
    }

    public Mono<AnalyticsDtos.DashboardResponse> dashboard(AuthUser user) {
        return persistenceBuffer.flushNow()
                .onErrorResume(error -> Mono.empty())
                .then(Mono.zip(
                        authService.requireUser(user.id()),
                        memberRepository.findByUserIdOrderByJoinedAtDesc(user.id()).collectList(),
                        loungeRepository.findByHostUserIdOrderByCreatedAtDesc(user.id())
                                .take(20).concatMap(loungeService::toSummary).collectList(),
                        recommendationService.recommend(user.id(), 10),
                        recommendationService.taste(user.id())))
                .flatMap(tuple -> {
                    List<LoungeMember> memberships = tuple.getT2();
                    List<String> loungeIds = memberships.stream()
                            .map(LoungeMember::getLoungeId).distinct().toList();
                    return Flux.fromIterable(loungeIds)
                            .concatMap(loungeRepository::findById)
                            .collectList()
                            .flatMap(lounges -> {
                                Map<String, DjLounge> byId = new LinkedHashMap<>();
                                for (DjLounge lounge : lounges) {
                                    byId.put(lounge.getId(), lounge);
                                }
                                List<DjLounge> activeLounges = new ArrayList<>();
                                List<AnalyticsDtos.HistoryItem> history = new ArrayList<>();
                                for (LoungeMember membership : memberships) {
                                    DjLounge lounge = byId.get(membership.getLoungeId());
                                    if (lounge == null) {
                                        continue;
                                    }
                                    history.add(new AnalyticsDtos.HistoryItem(
                                            lounge.getId(), lounge.getVibeProfile(), membership.getRole(),
                                            lounge.getStatus(), membership.getJoinedAt(), lounge.getEndedAt()));
                                    if ((LoungeStatus.LIVE.equals(lounge.getStatus())
                                            || LoungeStatus.SCHEDULED.equals(lounge.getStatus()))
                                            && membership.isActive()) {
                                        activeLounges.add(lounge);
                                    }
                                }
                                history.sort(Comparator.comparingLong(AnalyticsDtos.HistoryItem::joinedAt).reversed());
                                List<AnalyticsDtos.HistoryItem> finalHistory = history.stream().limit(50).toList();
                                return Flux.fromIterable(activeLounges)
                                        .concatMap(loungeService::toSummary)
                                        .collectList()
                                        .map(active -> new AnalyticsDtos.DashboardResponse(
                                                authService.toView(tuple.getT1()),
                                                active.stream().limit(20).toList(),
                                                tuple.getT3(),
                                                finalHistory,
                                                tuple.getT5(),
                                                tuple.getT4()
                                        ));
                            });
                });
    }

    public Mono<List<AnalyticsDtos.HistoryItem>> history(String userId) {
        return memberRepository.findByUserIdOrderByJoinedAtDesc(userId)
                .concatMap(member -> loungeRepository.findById(member.getLoungeId())
                        .map(lounge -> new AnalyticsDtos.HistoryItem(
                                lounge.getId(), lounge.getVibeProfile(), member.getRole(),
                                lounge.getStatus(), member.getJoinedAt(), lounge.getEndedAt())))
                .collectList();
    }

    private AnalyticsDtos.SessionAnalytics buildAnalytics(DjLounge lounge, List<QueueEvent> events,
                                                          List<ChatMessage> chats) {
        long now = System.currentTimeMillis();
        long startedAt = events.stream()
                .filter(event -> "lounge_started".equals(event.getEventType()))
                .mapToLong(QueueEvent::getCreatedAt)
                .findFirst()
                .orElse(lounge.getCreatedAt());
        Long endedAt = lounge.getEndedAt();
        long end = endedAt == null ? now : endedAt;
        long duration = Math.max(0, (end - startedAt) / 1000);

        int peak = lounge.getPeakParticipants();
        for (QueueEvent event : events) {
            if ("presence_join".equals(event.getEventType()) && event.getPayloadJson() != null) {
                try {
                    JsonNode node = objectMapper.readTree(event.getPayloadJson());
                    peak = Math.max(peak, node.path("participantCount").asInt(0));
                } catch (Exception ex) {
                    log.debug("Could not parse presence payload: {}", ex.getMessage());
                }
            }
        }

        long battles = countEvents(events, "battle_opened");
        long aiQuestions = countEvents(events, "ai_question");
        long votes = countEvents(events, "vote") + countEvents(events, "battle_vote");
        long segues = countEvents(events, "segue");
        long queueAdds = countEvents(events, "queue_add");
        long chatCount = chats.stream().filter(message -> "chat".equals(message.getMsgType())).count();

        TreeMap<Long, List<Double>> buckets = new TreeMap<>();
        for (ChatMessage message : chats) {
            if (!"chat".equals(message.getMsgType())) {
                continue;
            }
            long bucket = (message.getCreatedAt() / 60_000L) * 60_000L;
            buckets.computeIfAbsent(bucket, key -> new ArrayList<>()).add(message.getSentimentScore());
        }
        List<AnalyticsDtos.SentimentPoint> timeline = buckets.entrySet().stream()
                .map(entry -> new AnalyticsDtos.SentimentPoint(
                        entry.getKey(),
                        round(entry.getValue().stream().mapToDouble(Double::doubleValue).average().orElse(0)),
                        entry.getValue().size()))
                .toList();
        double averageSentiment = chats.stream()
                .filter(message -> "chat".equals(message.getMsgType()))
                .mapToDouble(ChatMessage::getSentimentScore)
                .average()
                .orElse(0);

        return new AnalyticsDtos.SessionAnalytics(
                lounge.getId(), lounge.getVibeProfile(), lounge.getStatus(), startedAt, endedAt,
                duration, peak, battles, aiQuestions, chatCount, votes, segues, queueAdds,
                round(averageSentiment), timeline);
    }

    private long countEvents(List<QueueEvent> events, String type) {
        return events.stream().filter(event -> type.equals(event.getEventType())).count();
    }

    private static double round(double value) {
        return Math.round(value * 10_000.0) / 10_000.0;
    }
}
