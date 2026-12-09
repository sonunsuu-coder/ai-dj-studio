package com.spotify.aidj.config;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.CacheControl;
import org.springframework.web.reactive.config.ResourceHandlerRegistry;
import org.springframework.web.reactive.config.WebFluxConfigurer;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.time.Duration;

@Slf4j
@Configuration
@RequiredArgsConstructor
public class WebConfig implements WebFluxConfigurer {

    private final AppProperties properties;

    @Override
    public void addResourceHandlers(ResourceHandlerRegistry registry) {
        Path directory = Paths.get(properties.getMedia().getDirectory()).toAbsolutePath().normalize();
        try {
            Files.createDirectories(directory.resolve("tracks"));
        } catch (IOException ex) {
            log.warn("Could not create media directory {}: {}", directory, ex.getMessage());
        }
        registry.addResourceHandler(properties.getMedia().getPublicPrefix() + "/**")
                .addResourceLocations(directory.toUri().toString())
                .setCacheControl(CacheControl.maxAge(Duration.ofHours(1)).cachePublic());
    }
}
