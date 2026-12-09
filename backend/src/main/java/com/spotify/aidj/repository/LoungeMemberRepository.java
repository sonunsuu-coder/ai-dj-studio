package com.spotify.aidj.repository;

import com.spotify.aidj.domain.LoungeMember;
import org.springframework.data.repository.reactive.ReactiveCrudRepository;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

public interface LoungeMemberRepository extends ReactiveCrudRepository<LoungeMember, String> {
    Flux<LoungeMember> findByLoungeIdAndActiveTrue(String loungeId);
    Flux<LoungeMember> findByLoungeId(String loungeId);
    Mono<LoungeMember> findByLoungeIdAndUserId(String loungeId, String userId);
    Flux<LoungeMember> findByUserIdAndActiveTrue(String userId);
    Flux<LoungeMember> findByUserIdOrderByJoinedAtDesc(String userId);
}
