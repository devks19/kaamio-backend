package com.gateway.main.infrastructure.security;

import com.gateway.main.infrastructure.config.GatewayProperties;
import com.gateway.main.shared.constants.GatewayConstants;
import com.gateway.main.shared.exception.ErrorCode;
import com.gateway.main.shared.response.GatewayErrorResponseWriter;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpMethod;
import org.springframework.http.server.reactive.ServerHttpRequest;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.ReactiveSecurityContextHolder;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ServerWebExchange;
import org.springframework.web.server.WebFilter;
import org.springframework.web.server.WebFilterChain;
import reactor.core.publisher.Mono;

import java.util.List;

/**
 * Enforces blocked operational routes, public route allowlists, JWT signature/expiry/revocation,
 * admin role restrictions, and trusted identity header injection for downstream microservices.
 */
@Component
@RequiredArgsConstructor
public class JwtAuthenticationWebFilter implements WebFilter {

    private final JwtVerificationService jwtVerificationService;
    private final ReactiveTokenRevocationService revocationService;
    private final RouteAccessPolicy accessPolicy;
    private final GatewayProperties properties;
    private final GatewayErrorResponseWriter errorWriter;

    @Override
    public Mono<Void> filter(ServerWebExchange exchange, WebFilterChain chain) {
        ServerHttpRequest request = exchange.getRequest();
        HttpMethod method = request.getMethod();
        String path = RouteAccessPolicy.normalizePath(request.getPath().value());

        if (accessPolicy.isBlockedInternalPath(path)) {
            return errorWriter.writeError(exchange, ErrorCode.FORBIDDEN, "Access to internal operational endpoints is forbidden");
        }

        if (accessPolicy.isPublicEndpoint(method, path)) {
            return chain.filter(exchange);
        }

        String authHeader = request.getHeaders().getFirst(GatewayConstants.HEADER_AUTHORIZATION);
        if (authHeader == null || !authHeader.startsWith(GatewayConstants.BEARER_PREFIX)) {
            return errorWriter.writeError(exchange, ErrorCode.UNAUTHORIZED, "Authentication is required to access this resource");
        }

        String token = authHeader.substring(GatewayConstants.BEARER_PREFIX.length()).trim();
        if (token.isEmpty()) {
            return errorWriter.writeError(exchange, ErrorCode.TOKEN_INVALID, "Access token is empty");
        }

        AuthenticatedIdentity identity;
        try {
            identity = jwtVerificationService.verifyAndParse(token);
        } catch (JwtTokenException ex) {
            return errorWriter.writeError(exchange, ex.getErrorCode(), ex.getMessage());
        }

        return revocationService.isTokenRevoked(identity)
                .flatMap(revoked -> {
                    if (Boolean.TRUE.equals(revoked)) {
                        return errorWriter.writeError(exchange, ErrorCode.TOKEN_REVOKED, "Access token has been revoked");
                    }

                    if (accessPolicy.requiresAdminRole(method, path) && !hasAdminRole(identity)) {
                        return errorWriter.writeError(
                                exchange,
                                ErrorCode.FORBIDDEN,
                                "Administrative role is required to access this operation"
                        );
                    }

                    List<SimpleGrantedAuthority> authorities = identity.roles().stream()
                            .map(SimpleGrantedAuthority::new)
                            .toList();
                    Authentication auth = new UsernamePasswordAuthenticationToken(identity, null, authorities);

                    exchange.getAttributes().put(GatewayConstants.ATTR_AUTHENTICATED_IDENTITY, identity);

                    ServerHttpRequest trustedRequest = request.mutate()
                            .headers(headers -> {
                                headers.set(GatewayConstants.HEADER_USER_ID, identity.userId().toString());
                                headers.set(GatewayConstants.HEADER_USER_ROLE, identity.primaryRole());
                                headers.set(GatewayConstants.HEADER_USER_ROLES, String.join(",", identity.roles()));
                                if (identity.email() != null && !identity.email().isBlank()) {
                                    headers.set(GatewayConstants.HEADER_USER_EMAIL, identity.email());
                                }
                                headers.set(GatewayConstants.HEADER_GATEWAY_AUTH, "true");
                            })
                            .build();

                    return chain.filter(exchange.mutate().request(trustedRequest).build())
                            .contextWrite(ReactiveSecurityContextHolder.withAuthentication(auth));
                })
                .onErrorResume(JwtTokenException.class, ex ->
                        errorWriter.writeError(exchange, ex.getErrorCode(), ex.getMessage()));
    }

    private boolean hasAdminRole(AuthenticatedIdentity identity) {
        if (identity.roles() == null || identity.roles().isEmpty()) {
            return false;
        }
        List<String> adminRoles = properties.getSecurity().getAdminRoles();
        for (String role : identity.roles()) {
            if (adminRoles.contains(role)) {
                return true;
            }
        }
        return false;
    }
}
