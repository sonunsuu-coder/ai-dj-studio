package com.spotify.aidj.web;

import com.spotify.aidj.dto.TrackDtos;
import com.spotify.aidj.service.MediaService;
import com.spotify.aidj.service.TrackService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.codec.multipart.FilePart;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestPart;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import reactor.core.publisher.Mono;

import java.util.Map;

@RestController
@RequestMapping("/api/v1/admin/tracks")
@RequiredArgsConstructor
@PreAuthorize("hasRole('ADMIN')")
public class AdminTrackController {

    private final TrackService trackService;
    private final MediaService mediaService;

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public Mono<TrackDtos.TrackDetail> create(@Valid @RequestBody TrackDtos.TrackCreateRequest request) {
        return trackService.create(request);
    }

    @PutMapping("/{trackId}")
    public Mono<TrackDtos.TrackDetail> update(@PathVariable String trackId,
                                              @Valid @RequestBody TrackDtos.TrackUpdateRequest request) {
        return trackService.update(trackId, request);
    }

    @DeleteMapping("/{trackId}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public Mono<Void> delete(@PathVariable String trackId) {
        return trackService.delete(trackId);
    }

    @PostMapping("/{trackId}/audio")
    public Mono<Map<String, String>> uploadAudio(@PathVariable String trackId,
                                                 @RequestPart("file") FilePart file) {
        return trackService.requireTrack(trackId)
                .flatMap(track -> mediaService.storeUpload(trackId, file))
                .flatMap(url -> trackService.updateAudioAsset(trackId, url).thenReturn(Map.of("audioAssetUrl", url)));
    }
}
