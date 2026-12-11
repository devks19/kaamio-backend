package com.user.main.infrastructure.security;

import com.user.main.shared.constants.SecurityConstants;
import com.user.main.shared.exception.TokenException;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.RequiredArgsConstructor;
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
import java.util.Set;

@Component
@RequiredArgsConstructor
public class JwtAuthenticationFilter extends OncePerRequestFilter {

    private final JwtTokenService jwtTokenService;
    private final TokenRevocationCheckService tokenRevocationCheckService;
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

            if (tokenRevocationCheckService.isAccessTokenBlacklisted(claims.jti())
                    || tokenRevocationCheckService.isUserTokenRevoked(claims.userId(), claims.issuedAt())) {
                restSecurityExceptionHandler.writeTokenError(request, response, "Access token has been revoked", "USER_TOKEN_REVOKED");
                return;
            }

            Set<String> roleSet = Set.copyOf(claims.roles());
            List<GrantedAuthority> authorities = new ArrayList<>(roleSet.size());
            for (String role : roleSet) {
                authorities.add(new SimpleGrantedAuthority(role));
            }

            AuthenticatedUser principal = new AuthenticatedUser(
                    claims.userId(),
                    claims.email(),
                    claims.jti(),
                    roleSet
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
