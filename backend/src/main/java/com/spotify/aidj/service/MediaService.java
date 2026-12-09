package com.spotify.aidj.service;

import com.spotify.aidj.config.AppProperties;
import com.spotify.aidj.domain.Track;
import com.spotify.aidj.exception.ApiException;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.core.io.buffer.DataBufferUtils;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.codec.multipart.FilePart;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Mono;
import reactor.core.scheduler.Schedulers;

import javax.sound.sampled.AudioFileFormat;
import javax.sound.sampled.AudioFormat;
import javax.sound.sampled.AudioInputStream;
import javax.sound.sampled.AudioSystem;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * Owns the media directory. Seeded tracks get deterministic synthetic WAVs generated from their
 * BPM/key/energy so the demo has real playable audio without licensing anything. Admins may
 * replace a generated file with an uploaded one.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class MediaService {

    private static final int SAMPLE_RATE = 22_050;
    private static final long MAX_UPLOAD_BYTES = 25L * 1024 * 1024;

    private static final Map<String, String> EXTENSIONS = Map.of(
            "audio/wav", ".wav",
            "audio/x-wav", ".wav",
            "audio/wave", ".wav",
            "audio/mpeg", ".mp3",
            "audio/mp3", ".mp3",
            "audio/ogg", ".ogg",
            "audio/webm", ".webm",
            "audio/mp4", ".m4a",
            "audio/x-m4a", ".m4a"
    );

    private static final Set<String> ALLOWED_TYPES = EXTENSIONS.keySet();

    private final AppProperties properties;

    public Mono<String> ensureTrackAudio(Track track) {
        String url = properties.getMedia().getPublicPrefix() + "/tracks/" + track.getId() + ".wav";
        Path target = tracksDirectory().resolve(track.getId() + ".wav");
        if (Files.exists(target)) {
            return Mono.just(url);
        }
        return Mono.fromCallable(() -> {
                    Files.createDirectories(target.getParent());
                    writeWav(target, synthesize(track));
                    log.info("Generated synthetic audio for {} at {} ({}s)", track.getId(),
                            target, track.getDurationSeconds());
                    return url;
                })
                .subscribeOn(Schedulers.boundedElastic());
    }

    public Mono<String> storeUpload(String trackId, FilePart file) {
        String contentType = file.headers().getContentType() == null
                ? "" : file.headers().getContentType().toString().toLowerCase(Locale.ROOT);
        String baseType = contentType.split(";")[0].trim();
        if (!ALLOWED_TYPES.contains(baseType)) {
            return Mono.error(new ApiException(HttpStatus.UNSUPPORTED_MEDIA_TYPE, "unsupported_audio_type",
                    "Upload a WAV, MP3, OGG, WebM, or M4A file"));
        }
        Long declaredLength = file.headers().getContentLength();
        if (declaredLength > MAX_UPLOAD_BYTES) {
            return Mono.error(new ApiException(HttpStatus.PAYLOAD_TOO_LARGE, "audio_too_large",
                    "Audio files must be 25 MB or smaller"));
        }
        String extension = EXTENSIONS.get(baseType);
        Path directory = tracksDirectory();
        Path target = directory.resolve(trackId + extension).normalize();
        if (!target.startsWith(directory)) {
            return Mono.error(ApiException.badRequest("invalid_track_id", "Invalid track id"));
        }
        return Mono.fromCallable(() -> Files.createDirectories(directory))
                .subscribeOn(Schedulers.boundedElastic())
                .then(DataBufferUtils.write(file.content(), target))
                .then(Mono.fromCallable(() -> {
                    if (Files.size(target) > MAX_UPLOAD_BYTES) {
                        Files.deleteIfExists(target);
                        throw new ApiException(HttpStatus.PAYLOAD_TOO_LARGE, "audio_too_large",
                                "Audio files must be 25 MB or smaller");
                    }
                    return properties.getMedia().getPublicPrefix() + "/tracks/" + trackId + extension;
                }).subscribeOn(Schedulers.boundedElastic()))
                .doOnError(error -> {
                    try {
                        Files.deleteIfExists(target);
                    } catch (IOException ignored) {
                        // best-effort cleanup
                    }
                });
    }

    private Path tracksDirectory() {
        return Paths.get(properties.getMedia().getDirectory())
                .toAbsolutePath().normalize().resolve("tracks");
    }

    private void writeWav(Path target, byte[] pcm) throws IOException {
        AudioFormat format = new AudioFormat(SAMPLE_RATE, 16, 1, true, false);
        try (AudioInputStream stream = new AudioInputStream(new ByteArrayInputStream(pcm), format,
                pcm.length / format.getFrameSize())) {
            AudioSystem.write(stream, AudioFileFormat.Type.WAVE, target.toFile());
        }
    }

    /**
     * Tiny deterministic synthesizer: kick, bass, chord pad, arpeggio, and offbeat hats derived
     * from the track's Camelot key, BPM, and energy. It is intentionally simple, but it is real
     * audio the browser can play and mix.
     */
    private byte[] synthesize(Track track) {
        int duration = Math.max(5, track.getDurationSeconds());
        int frames = duration * SAMPLE_RATE;
        byte[] out = new byte[frames * 2];
        double beat = 60.0 / Math.max(30.0, track.getBpm());
        int rootMidi = rootMidi(track.getCamelotKey());
        boolean minor = track.getCamelotKey().endsWith("A");
        int[] chord = minor ? new int[]{0, 3, 7} : new int[]{0, 4, 7};
        long seed = track.getId().hashCode();
        int[] arp = new int[8];
        for (int i = 0; i < arp.length; i++) {
            seed = seed * 6364136223846793005L + 1442695040888963407L;
            arp[i] = chord[(int) ((seed >>> 33) % chord.length)] + (((seed >>> 40) & 1) == 0 ? 12 : 0);
        }
        double energy = Math.max(0.0, Math.min(1.0, track.getEnergy()));
        double drive = 1.1 + energy;

        for (int i = 0; i < frames; i++) {
            double t = (double) i / SAMPLE_RATE;
            double beatPos = t / beat;
            double beatPhase = beatPos - Math.floor(beatPos);
            int beatIndex = (int) Math.floor(beatPos);
            int barIndex = beatIndex / 4;
            double barPos = beatPos / 4.0;
            double barPhase = barPos - Math.floor(barPos);

            double value = 0;

            double kickEnv = Math.exp(-beatPhase * 16.0);
            if (beatPhase < 0.35) {
                value += Math.sin(2 * Math.PI * (46 + 52 * kickEnv) * t) * kickEnv * 0.36;
            }

            double bassEnv = Math.exp(-beatPhase * 2.8) * (1 - Math.exp(-beatPhase * 50));
            double bassFreq = midiToFreq(rootMidi - 12 + chord[beatIndex % chord.length]);
            value += Math.sin(2 * Math.PI * bassFreq * t) * bassEnv * 0.17;

            double padEnv = Math.min(1.0, barPhase * 10) * Math.min(1.0, (1 - barPhase) * 10);
            for (int n : chord) {
                double freq = midiToFreq(rootMidi + n);
                value += Math.sin(2 * Math.PI * freq * t + barIndex * 0.7) * padEnv * 0.045;
                value += Math.sin(2 * Math.PI * freq * 2 * t) * padEnv * 0.012;
            }

            double eighthPos = beatPos * 2;
            int eighthIndex = (int) Math.floor(eighthPos);
            double eighthPhase = eighthPos - eighthIndex;
            double arpEnv = Math.exp(-eighthPhase * 5.5) * (1 - Math.exp(-eighthPhase * 80));
            int note = rootMidi + 12 + arp[Math.floorMod(eighthIndex, arp.length)];
            value += Math.sin(2 * Math.PI * midiToFreq(note) * t) * arpEnv * 0.065;

            if (beatPhase >= 0.5) {
                double hatPhase = (beatPhase - 0.5) * 2;
                double hatEnv = Math.exp(-hatPhase * 45);
                seed = seed * 6364136223846793005L + 1442695040888963407L;
                double noise = ((seed >>> 40) / (double) (1L << 24)) * 2 - 1;
                value += noise * hatEnv * 0.03;
            }

            double fade = Math.min(1.0, t / 0.8) * Math.min(1.0, (duration - t) / 1.2);
            value = Math.tanh(value * drive) * fade;
            short sample = (short) Math.max(-32_768, Math.min(32_767, (int) (value * 32_767)));
            out[i * 2] = (byte) (sample & 0xff);
            out[i * 2 + 1] = (byte) ((sample >> 8) & 0xff);
        }
        return out;
    }

    private static double midiToFreq(int midi) {
        return 440.0 * Math.pow(2.0, (midi - 69) / 12.0);
    }

    private static int rootMidi(String camelotKey) {
        if (camelotKey == null || camelotKey.length() < 2) {
            return 57;
        }
        int number;
        try {
            number = Integer.parseInt(camelotKey.substring(0, camelotKey.length() - 1));
        } catch (NumberFormatException ex) {
            return 57;
        }
        boolean minor = camelotKey.endsWith("A");
        // Root pitch classes for Camelot 1..12 (A/B), as MIDI notes around A3.
        int[] minorRoots = {56, 51, 58, 53, 48, 55, 50, 57, 52, 59, 54, 49};
        int[] majorRoots = {59, 54, 49, 56, 51, 58, 53, 48, 55, 50, 57, 52};
        int[] roots = minor ? minorRoots : majorRoots;
        return roots[Math.floorMod(number - 1, 12)];
    }
}
