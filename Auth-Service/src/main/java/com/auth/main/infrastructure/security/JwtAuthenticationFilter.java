package com.auth.main.infrastructure.security;

import com.auth.main.shared.constants.SecurityConstants;
import com.auth.main.shared.exception.TokenException;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.web.authentication.WebAuthenticationDetailsSource;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

@Component
@RequiredArgsConstructor
public class JwtAuthenticationFilter extends OncePerRequestFilter {

    private final JwtTokenService jwtTokenService;
    private final TokenRevocationCacheService tokenRevocationCacheService;
    private final ObjectProvider<UserSecurityContextResolver> securityContextResolverProvider;
    private final RestSecurityExceptionHandler restSecurityExceptionHandler;

    @Override
    protected void doFilterInternal(
            HttpServletRequest request,
            HttpServletResponse response,
            FilterChain filterChain
    ) throws ServletException, IOException {
        String header = request.getHeader(SecurityConstants.HEADER_AUTHORIZATION);
        if (header == null || !header.startsWith(SecurityConstants.BEARER_PREFIX)) {
            filterChain.doFilter(request, response);
            return;
        }

        String token = header.substring(SecurityConstants.BEARER_PREFIX.length()).trim();
        if (token.isEmpty()) {
            filterChain.doFilter(request, response);
            return;
        }

        try {
            JwtClaims claims = jwtTokenService.parseAndValidate(token);

            if (tokenRevocationCacheService.isAccessTokenBlacklisted(claims.jti())
                    || tokenRevocationCacheService.isUserTokenRevoked(claims.userId(), claims.issuedAt())) {
                restSecurityExceptionHandler.writeTokenError(request, response, "Access token has been revoked", "AUTH_TOKEN_REVOKED");
                return;
            }

            UserSecurityContextResolver resolver = securityContextResolverProvider.getIfAvailable();
            if (resolver == null) {
                restSecurityExceptionHandler.writeUnauthorized(request, response, "Security context resolver unavailable");
                return;
            }

            UserSecurityContextResolver.ResolvedSecuritySnapshot snapshot = resolver.resolveActiveUserSnapshot(claims.userId());
            if (!snapshot.active()) {
                restSecurityExceptionHandler.writeForbidden(request, response, "Account is not active", "AUTH_ACCOUNT_INACTIVE");
                return;
            }

            List<GrantedAuthority> authorities = new ArrayList<>(snapshot.roles().size() + snapshot.permissions().size());
            for (String role : snapshot.roles()) {
                authorities.add(new SimpleGrantedAuthority(role));
            }
            for (String perm : snapshot.permissions()) {
                authorities.add(new SimpleGrantedAuthority(perm));
            }

            AuthenticatedUser principal = new AuthenticatedUser(
                    claims.userId(),
                    claims.email(),
                    claims.jti(),
                    snapshot.roles(),
                    snapshot.permissions(),
                    snapshot.maxHierarchyLevel()
            );

            UsernamePasswordAuthenticationToken authentication =
                    new UsernamePasswordAuthenticationToken(principal, null, authorities);
            authentication.setDetails(new WebAuthenticationDetailsSource().buildDetails(request));
            SecurityContextHolder.getContext().setAuthentication(authentication);

            filterChain.doFilter(request, response);
        } catch (TokenException ex) {
            SecurityContextHolder.clearContext();
            restSecurityExceptionHandler.writeTokenError(request, response, ex.getMessage(), ex.getErrorCode().getCode());
        }
    }
}
