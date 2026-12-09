package com.spotify.aidj.security;

import com.spotify.aidj.exception.ApiException;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.ReactiveSecurityContextHolder;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;

@Component
public class CurrentUser {

    public Mono<AuthUser> require() {
        return ReactiveSecurityContextHolder.getContext()
                .map(context -> context.getAuthentication())
                .map(Authentication::getPrincipal)
                .ofType(AuthUser.class)
                .switchIfEmpty(Mono.error(ApiException.unauthorized("A valid access token is required")));
    }
}
