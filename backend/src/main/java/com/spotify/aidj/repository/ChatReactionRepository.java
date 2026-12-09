package com.spotify.aidj.repository;

import com.spotify.aidj.domain.ChatReaction;
import org.springframework.data.repository.reactive.ReactiveCrudRepository;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.util.Collection;

public interface ChatReactionRepository extends ReactiveCrudRepository<ChatReaction, String> {
    Flux<ChatReaction> findByMessageId(String messageId);
    Flux<ChatReaction> findByMessageIdIn(Collection<String> messageIds);
    Mono<ChatReaction> findByMessageIdAndUserIdAndEmoji(String messageId, String userId, String emoji);
    Mono<Long> countByMessageId(String messageId);
}
