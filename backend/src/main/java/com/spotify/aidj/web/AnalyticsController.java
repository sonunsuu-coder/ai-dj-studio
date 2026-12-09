package com.spotify.aidj.web;

import com.spotify.aidj.dto.AnalyticsDtos;
import com.spotify.aidj.exception.ApiException;
import com.spotify.aidj.security.AuthUser;
import com.spotify.aidj.security.CurrentUser;
import com.spotify.aidj.service.AnalyticsService;
import com.spotify.aidj.service.LoungeService;
import com.spotify.aidj.service.RecommendationService;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import reactor.core.publisher.Mono;

import java.util.List;

@RestController
@RequestMapping("/api/v1")
@RequiredArgsConstructor
public class AnalyticsController {

    private final AnalyticsService analyticsService;
    private final RecommendationService recommendationService;
    private final LoungeService loungeService;
    private final CurrentUser currentUser;

    @GetMapping("/lounges/{loungeId}/analytics")
    public Mono<AnalyticsDtos.SessionAnalytics> session(@PathVariable String loungeId) {
        return currentUser.require()
                .flatMap(user -> loungeService.getOrLoadRoom(loungeId)
                        .flatMap(room -> {
                            if (!room.canControl(user)) {
                                return Mono.error(ApiException.forbidden(
                                        "Only the Host, a Co-DJ, or an Admin can view session analytics"));
                            }
                            return analyticsService.sessionAnalytics(loungeId);
                        }));
    }

    @GetMapping("/me/dashboard")
    public Mono<AnalyticsDtos.DashboardResponse> dashboard() {
        return currentUser.require().flatMap(analyticsService::dashboard);
    }

    @GetMapping("/me/recommendations")
    public Mono<List<AnalyticsDtos.RecommendationView>> recommendations(
            @RequestParam(defaultValue = "10") int limit) {
        return currentUser.require()
                .flatMap(user -> recommendationService.recommend(user.id(), Math.max(1, Math.min(50, limit))));
    }

    @GetMapping("/me/taste")
    public Mono<AnalyticsDtos.TasteProfile> taste() {
        return currentUser.require().flatMap(user -> recommendationService.taste(user.id()));
    }

    @GetMapping("/me/history")
    public Mono<List<AnalyticsDtos.HistoryItem>> history() {
        return currentUser.require().flatMap(user -> analyticsService.history(user.id()));
    }
}
