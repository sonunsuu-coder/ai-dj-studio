package com.spotify.aidj.service;

import com.spotify.aidj.domain.ChatMessage;
import com.spotify.aidj.domain.ChatReaction;
import com.spotify.aidj.domain.Interaction;
import com.spotify.aidj.domain.QueueEvent;
import com.spotify.aidj.repository.ChatMessageRepository;
import com.spotify.aidj.repository.ChatReactionRepository;
import com.spotify.aidj.repository.InteractionRepository;
import com.spotify.aidj.repository.QueueEventRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Mono;

import java.util.ArrayList;
import java.util.List;
import java.util.Queue;
import java.util.concurrent.ConcurrentLinkedQueue;

/**
 * Batches high-frequency writes (chat, queue events, interactions, reactions) so a burst of
 * votes/chat cannot turn the database into the real-time bottleneck. Flushes at most once a
 * second and on demand before analytics or lounge shutdown.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class PersistenceBuffer {

    private static final int MAX_BATCH = 500;

    private final ChatMessageRepository chatMessageRepository;
    private final QueueEventRepository queueEventRepository;
    private final InteractionRepository interactionRepository;
    private final ChatReactionRepository chatReactionRepository;

    private final Queue<ChatMessage> chatQueue = new ConcurrentLinkedQueue<>();
    private final Queue<QueueEvent> eventQueue = new ConcurrentLinkedQueue<>();
    private final Queue<Interaction> interactionQueue = new ConcurrentLinkedQueue<>();
    private final Queue<ChatReaction> reactionQueue = new ConcurrentLinkedQueue<>();

    public void enqueueChat(ChatMessage message) {
        chatQueue.add(message);
    }

    public void enqueueEvent(QueueEvent event) {
        eventQueue.add(event);
    }

    public void enqueueInteraction(Interaction interaction) {
        interactionQueue.add(interaction);
    }

    public void enqueueReaction(ChatReaction reaction) {
        reactionQueue.add(reaction);
    }

    @Scheduled(fixedDelay = 1000)
    public void scheduledFlush() {
        flushNow().subscribe(
                ignored -> {
                },
                error -> log.error("Scheduled persistence flush failed", error)
        );
    }

    public Mono<Void> flushNow() {
        List<ChatMessage> chats = drain(chatQueue);
        List<QueueEvent> events = drain(eventQueue);
        List<Interaction> interactions = drain(interactionQueue);
        List<ChatReaction> reactions = drain(reactionQueue);
        if (chats.isEmpty() && events.isEmpty() && interactions.isEmpty() && reactions.isEmpty()) {
            return Mono.empty();
        }
        return chatMessageRepository.saveAll(chats).then()
                .then(queueEventRepository.saveAll(events).then())
                .then(interactionRepository.saveAll(interactions).then())
                .then(chatReactionRepository.saveAll(reactions).then())
                .doOnError(error -> {
                    chatQueue.addAll(chats);
                    eventQueue.addAll(events);
                    interactionQueue.addAll(interactions);
                    reactionQueue.addAll(reactions);
                    log.error("Persistence flush failed; requeued {} chat / {} events", chats.size(), events.size(), error);
                });
    }

    public int pendingChats() {
        return chatQueue.size();
    }

    public int pendingEvents() {
        return eventQueue.size();
    }

    private <T> List<T> drain(Queue<T> queue) {
        List<T> batch = new ArrayList<>();
        for (int i = 0; i < MAX_BATCH; i++) {
            T item = queue.poll();
            if (item == null) {
                break;
            }
            batch.add(item);
        }
        return batch;
    }
}
