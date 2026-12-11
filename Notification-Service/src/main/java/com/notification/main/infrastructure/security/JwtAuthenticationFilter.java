package com.notification.main.infrastructure.security;

import com.notification.main.shared.constants.SecurityConstants;
import com.notification.main.shared.exception.ErrorCode;
import com.notification.main.shared.exception.TokenException;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.web.authentication.WebAuthenticationDetailsSource;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.util.List;

@Component
@RequiredArgsConstructor
public class JwtAuthenticationFilter extends OncePerRequestFilter {

    private final JwtTokenService jwtTokenService;
    private final TokenRevocationCheckService tokenRevocationCheckService;
    private final RestSecurityExceptionHandler securityExceptionHandler;

    @Override
    protected void doFilterInternal(
            HttpServletRequest request,
            HttpServletResponse response,
            FilterChain filterChain
    ) throws ServletException, IOException {
        String authHeader = request.getHeader(SecurityConstants.HEADER_AUTHORIZATION);
        if (authHeader == null || !authHeader.startsWith(SecurityConstants.BEARER_PREFIX)) {
            filterChain.doFilter(request, response);
            return;
        }

        String token = authHeader.substring(SecurityConstants.BEARER_PREFIX.length()).trim();
        if (token.isEmpty()) {
            SecurityContextHolder.clearContext();
            securityExceptionHandler.writeTokenError(request, response, "Access token is empty", ErrorCode.TOKEN_INVALID.getCode());
            return;
        }

        try {
            JwtClaims claims = jwtTokenService.parseAndValidate(token);
            if (tokenRevocationCheckService.isAccessTokenBlacklisted(claims.jti())
                    || tokenRevocationCheckService.isUserTokenRevoked(claims.userId(), claims.issuedAt())) {
                throw new TokenException(ErrorCode.TOKEN_REVOKED, "Access token has been revoked");
            }

            List<SimpleGrantedAuthority> authorities = claims.roles().stream()
                    .map(SimpleGrantedAuthority::new)
                    .toList();

            AuthenticatedUser principal = new AuthenticatedUser(
                    claims.userId(),
                    claims.email(),
                    claims.roles(),
                    claims.jti()
            );
            UsernamePasswordAuthenticationToken authentication =
                    new UsernamePasswordAuthenticationToken(principal, null, authorities);
            authentication.setDetails(new WebAuthenticationDetailsSource().buildDetails(request));
            SecurityContextHolder.getContext().setAuthentication(authentication);

            filterChain.doFilter(request, response);
        } catch (TokenException ex) {
            SecurityContextHolder.clearContext();
            securityExceptionHandler.writeTokenError(request, response, ex.getMessage(), ex.getErrorCode().getCode());
        }
    }
}
