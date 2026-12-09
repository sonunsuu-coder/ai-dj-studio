package com.spotify.aidj.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.util.ArrayList;
import java.util.List;

@ConfigurationProperties(prefix = "app")
public class AppProperties {

    private final Jwt jwt = new Jwt();
    private final Media media = new Media();
    private final Seed seed = new Seed();
    private final Cors cors = new Cors();
    private final Playback playback = new Playback();
    private final Ai ai = new Ai();

    public Jwt getJwt() { return jwt; }
    public Media getMedia() { return media; }
    public Seed getSeed() { return seed; }
    public Cors getCors() { return cors; }
    public Playback getPlayback() { return playback; }
    public Ai getAi() { return ai; }

    public static class Jwt {
        private String secret = "";
        private int accessTokenMinutes = 30;
        private int refreshTokenDays = 7;

        public String getSecret() { return secret; }
        public void setSecret(String secret) { this.secret = secret; }
        public int getAccessTokenMinutes() { return accessTokenMinutes; }
        public void setAccessTokenMinutes(int accessTokenMinutes) { this.accessTokenMinutes = accessTokenMinutes; }
        public int getRefreshTokenDays() { return refreshTokenDays; }
        public void setRefreshTokenDays(int refreshTokenDays) { this.refreshTokenDays = refreshTokenDays; }
    }

    public static class Media {
        private String directory = "./uploads";
        private String publicPrefix = "/media";

        public String getDirectory() { return directory; }
        public void setDirectory(String directory) { this.directory = directory; }
        public String getPublicPrefix() { return publicPrefix; }
        public void setPublicPrefix(String publicPrefix) { this.publicPrefix = publicPrefix; }
    }

    public static class Seed {
        private boolean enabled = true;

        public boolean isEnabled() { return enabled; }
        public void setEnabled(boolean enabled) { this.enabled = enabled; }
    }

    public static class Cors {
        private List<String> allowedOrigins = new ArrayList<>(List.of("http://localhost:5173", "http://127.0.0.1:5173"));

        public List<String> getAllowedOrigins() { return allowedOrigins; }
        public void setAllowedOrigins(List<String> allowedOrigins) { this.allowedOrigins = allowedOrigins; }
    }

    public static class Playback {
        private int outroWindowSeconds = 12;
        private boolean autoAdvance = true;
        private long tickMillis = 1000;

        public int getOutroWindowSeconds() { return outroWindowSeconds; }
        public void setOutroWindowSeconds(int outroWindowSeconds) { this.outroWindowSeconds = outroWindowSeconds; }
        public boolean isAutoAdvance() { return autoAdvance; }
        public void setAutoAdvance(boolean autoAdvance) { this.autoAdvance = autoAdvance; }
        public long getTickMillis() { return tickMillis; }
        public void setTickMillis(long tickMillis) { this.tickMillis = tickMillis; }
    }

    public static class Ai {
        private String provider = "template";
        private String baseUrl = "";
        private String model = "";
        private String apiKey = "";
        private int timeoutSeconds = 12;

        public String getProvider() { return provider; }
        public void setProvider(String provider) { this.provider = provider; }
        public String getBaseUrl() { return baseUrl; }
        public void setBaseUrl(String baseUrl) { this.baseUrl = baseUrl; }
        public String getModel() { return model; }
        public void setModel(String model) { this.model = model; }
        public String getApiKey() { return apiKey; }
        public void setApiKey(String apiKey) { this.apiKey = apiKey; }
        public int getTimeoutSeconds() { return timeoutSeconds; }
        public void setTimeoutSeconds(int timeoutSeconds) { this.timeoutSeconds = timeoutSeconds; }
    }
}
