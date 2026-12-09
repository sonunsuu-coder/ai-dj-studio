package com.spotify.aidj.service;

import com.spotify.aidj.domain.ChatMessage;
import com.spotify.aidj.domain.ChatReaction;
import com.spotify.aidj.domain.User;
import com.spotify.aidj.dto.AiDtos;
import com.spotify.aidj.dto.LoungeDtos;
import com.spotify.aidj.exception.ApiException;
import com.spotify.aidj.repository.ChatMessageRepository;
import com.spotify.aidj.repository.ChatReactionRepository;
import com.spotify.aidj.repository.UserRepository;
import com.spotify.aidj.room.RoomState;
import com.spotify.aidj.security.AuthUser;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Mono;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

@Service
@RequiredArgsConstructor
public class ChatService {

    private final ChatMessageRepository chatMessageRepository;
    private final ChatReactionRepository chatReactionRepository;
    private final UserRepository userRepository;
    private final SentimentService sentimentService;
    private final EventLogService eventLogService;
    private final PersistenceBuffer persistenceBuffer;

    public LoungeDtos.ChatMessageView sendMessage(RoomState room, AuthUser user, String rawBody) {
        requireMember(room, user);
        if (room.isMuted(user.id())) {
            throw ApiException.forbidden("You are muted in this lounge");
        }
        String body = InputSanitizer.chat(rawBody, 500);
        if (body.isBlank()) {
            throw ApiException.badRequest("empty_message", "Message cannot be empty");
        }
        SentimentService.SentimentResult sentiment = sentimentService.score(body);
        long now = System.currentTimeMillis();
        room.sentiment().add(sentiment.score(), now);

        ChatMessage message = ChatMessage.builder()
                .id("msg_" + UUID.randomUUID().toString().replace("-", "").substring(0, 14))
                .loungeId(room.loungeId())
                .userId(user.id())
                .msgType("chat")
                .body(body)
                .sentimentScore(sentiment.score())
                .sentimentBucket(sentiment.bucket())
                .tsSeconds(room.currentTs(now))
                .createdAt(now)
                .build();
        persistenceBuffer.enqueueChat(message);
        eventLogService.append(room.loungeId(), user.id(), "chat", Map.of(
                "messageId", message.getId(),
                "sentimentScore", sentiment.score(),
                "bucket", sentiment.bucket()
        ));

        LoungeDtos.ChatMessageView view = toView(message, user.displayName(), List.of());
        room.broadcast("lounge.chat.message", view);
        room.broadcast("lounge.sentiment.score", sentimentView(room));
        room.touch();
        return view;
    }

    public Mono<List<LoungeDtos.ChatMessageView>> history(RoomState room, int limit) {
        int safeLimit = Math.max(1, Math.min(200, limit));
        return chatMessageRepository.findTop200ByLoungeIdOrderByCreatedAtDesc(room.loungeId())
                .collectList()
                .flatMap(messages -> {
                    Collections.reverse(messages);
                    List<ChatMessage> limited = messages.size() > safeLimit
                            ? messages.subList(messages.size() - safeLimit, messages.size())
                            : messages;
                    if (limited.isEmpty()) {
                        return Mono.just(List.of());
                    }
                    Set<String> userIds = new LinkedHashSet<>();
                    for (ChatMessage message : limited) {
                        if (message.getUserId() != null) {
                            userIds.add(message.getUserId());
                        }
                    }
                    List<String> messageIds = limited.stream().map(ChatMessage::getId).toList();
                    Mono<Map<String, String>> namesMono = userIds.isEmpty()
                            ? Mono.just(Map.of())
                            : userRepository.findAllById(userIds)
                            .collectMap(User::getId, User::getDisplayName);
                    Mono<Map<String, List<ChatReaction>>> reactionsMono = chatReactionRepository
                            .findByMessageIdIn(messageIds)
                            .collectMultimap(ChatReaction::getMessageId, reaction -> reaction)
                            .map(map -> {
                                Map<String, List<ChatReaction>> result = new HashMap<>();
                                map.forEach((key, value) -> result.put(key, new ArrayList<>(value)));
                                return result;
                            });
                    return Mono.zip(namesMono, reactionsMono)
                            .map(tuple -> {
                                Map<String, String> names = tuple.getT1();
                                Map<String, List<ChatReaction>> reactions = tuple.getT2();
                                return limited.stream()
                                        .map(message -> toView(message,
                                                displayName(message, names),
                                                reactionViews(reactions.getOrDefault(message.getId(), List.of()))))
                                        .toList();
                            });
                });
    }

    public Mono<Void> react(RoomState room, AuthUser user, String messageId, String rawEmoji) {
        requireMember(room, user);
        String emoji = InputSanitizer.plain(rawEmoji, 16);
        if (emoji.isBlank()) {
            return Mono.error(ApiException.badRequest("invalid_emoji", "Emoji cannot be empty"));
        }
        return chatMessageRepository.findById(messageId)
                .filter(message -> message.getLoungeId().equals(room.loungeId()))
                .switchIfEmpty(Mono.error(ApiException.notFound("message_not_found", "Chat message not found")))
                .flatMap(message -> chatReactionRepository
                        .findByMessageIdAndUserIdAndEmoji(messageId, user.id(), emoji)
                        .flatMap(existing -> {
                            broadcastReaction(room, messageId, emoji, user);
                            return Mono.just(existing);
                        })
                        .switchIfEmpty(Mono.defer(() -> {
                            ChatReaction reaction = ChatReaction.builder()
                                    .id("rx_" + UUID.randomUUID().toString().replace("-", "").substring(0, 14))
                                    .messageId(messageId)
                                    .userId(user.id())
                                    .emoji(emoji)
                                    .createdAt(System.currentTimeMillis())
                                    .build();
                            return chatReactionRepository.save(reaction)
                                    .doOnNext(saved -> {
                                        persistenceBuffer.enqueueReaction(saved);
                                        broadcastReaction(room, messageId, emoji, user);
                                    });
                        }))
                        .then());
    }

    public void typing(RoomState room, AuthUser user, boolean typing) {
        requireMember(room, user);
        room.broadcast("lounge.chat.typing", Map.of(
                "userId", user.id(),
                "displayName", user.displayName(),
                "typing", typing
        ));
    }

    public LoungeDtos.ChatMessageView postAiAnswer(RoomState room, String question, AiDtos.AskResponse answer) {
        long now = System.currentTimeMillis();
        ChatMessage message = ChatMessage.builder()
                .id("msg_" + UUID.randomUUID().toString().replace("-", "").substring(0, 14))
                .loungeId(room.loungeId())
                .userId(null)
                .msgType("ai_answer")
                .body(answer.answer())
                .sentimentScore(0)
                .sentimentBucket("neutral")
                .tsSeconds(room.currentTs(now))
                .createdAt(now)
                .build();
        persistenceBuffer.enqueueChat(message);
        eventLogService.append(room.loungeId(), null, "ai_question", Map.of(
                "question", question,
                "trackId", answer.trackId(),
                "grounded", answer.grounded()
        ));
        LoungeDtos.ChatMessageView view = toView(message, "AI DJ", List.of());
        room.broadcast("lounge.chat.message", view);
        room.broadcast("lounge.ai.answer", answer);
        return view;
    }

    public LoungeDtos.ChatMessageView postAnnouncement(RoomState room, String text, String relatedTrackId,
                                                       List<String> sourceEvents) {
        long now = System.currentTimeMillis();
        ChatMessage message = ChatMessage.builder()
                .id("msg_" + UUID.randomUUID().toString().replace("-", "").substring(0, 14))
                .loungeId(room.loungeId())
                .userId(null)
                .msgType("dj_announcement")
                .body(text)
                .sentimentScore(0)
                .sentimentBucket("neutral")
                .tsSeconds(room.currentTs(now))
                .createdAt(now)
                .build();
        persistenceBuffer.enqueueChat(message);
        LoungeDtos.ChatMessageView view = toView(message, "AI DJ", List.of());
        room.broadcast("lounge.chat.message", view);
        room.broadcast("lounge.ai.dj_announcement", Map.of(
                "text", text,
                "relatedTrackId", relatedTrackId == null ? "" : relatedTrackId,
                "sourceEvents", sourceEvents == null ? List.of() : sourceEvents
        ));
        return view;
    }

    public LoungeDtos.SentimentView sentimentView(RoomState room) {
        var snapshot = room.sentiment().snapshot(System.currentTimeMillis());
        return new LoungeDtos.SentimentView(snapshot.score(), snapshot.bucket(), snapshot.sampleSize(),
                snapshot.windowSeconds(), snapshot.positiveShare(), snapshot.negativeShare());
    }

    public LoungeDtos.ChatMessageView toView(ChatMessage message, String displayName,
                                             List<LoungeDtos.ReactionView> reactions) {
        return new LoungeDtos.ChatMessageView(
                message.getId(),
                message.getUserId(),
                displayName,
                message.getMsgType(),
                message.getBody(),
                message.getSentimentScore(),
                message.getSentimentBucket(),
                message.getTsSeconds(),
                message.getCreatedAt(),
                reactions
        );
    }

    private List<LoungeDtos.ReactionView> reactionViews(List<ChatReaction> reactions) {
        Map<String, Integer> counts = new LinkedHashMap<>();
        for (ChatReaction reaction : reactions) {
            counts.merge(reaction.getEmoji(), 1, Integer::sum);
        }
        return counts.entrySet().stream()
                .map(entry -> new LoungeDtos.ReactionView(entry.getKey(), entry.getValue()))
                .toList();
    }

    private String displayName(ChatMessage message, Map<String, String> names) {
        if (message.getUserId() == null) {
            return "ai_answer".equals(message.getMsgType()) || "dj_announcement".equals(message.getMsgType())
                    ? "AI DJ" : "System";
        }
        return names.getOrDefault(message.getUserId(), "Guest");
    }

    private void broadcastReaction(RoomState room, String messageId, String emoji, AuthUser user) {
        room.broadcast("lounge.chat.reaction", Map.of(
                "messageId", messageId,
                "emoji", emoji,
                "userId", user.id(),
                "displayName", user.displayName()
        ));
    }

    private void requireMember(RoomState room, AuthUser user) {
        if (!user.isAdmin() && !room.isMember(user.id())) {
            throw ApiException.forbidden("Join this lounge before chatting");
        }
    }
}
