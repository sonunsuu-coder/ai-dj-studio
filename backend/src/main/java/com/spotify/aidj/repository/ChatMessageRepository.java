package com.spotify.aidj.repository;

import com.spotify.aidj.domain.ChatMessage;
import org.springframework.data.repository.reactive.ReactiveCrudRepository;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

public interface ChatMessageRepository extends ReactiveCrudRepository<ChatMessage, String> {
    Flux<ChatMessage> findByLoungeIdOrderByCreatedAtAsc(String loungeId);
    Flux<ChatMessage> findTop200ByLoungeIdOrderByCreatedAtDesc(String loungeId);
    Flux<ChatMessage> findByLoungeIdAndCreatedAtGreaterThanEqualOrderByCreatedAtAsc(String loungeId, long since);
    Mono<Long> countByLoungeId(String loungeId);
    Mono<Long> countByLoungeIdAndMsgType(String loungeId, String msgType);
}
