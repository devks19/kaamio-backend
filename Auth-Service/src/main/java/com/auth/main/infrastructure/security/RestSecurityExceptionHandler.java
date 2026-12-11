package com.auth.main.infrastructure.security;

import com.auth.main.shared.constants.SecurityConstants;
import com.auth.main.shared.response.ApiResponse;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.RequiredArgsConstructor;
import org.slf4j.MDC;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.AuthenticationException;
import org.springframework.security.web.AuthenticationEntryPoint;
import org.springframework.security.web.access.AccessDeniedHandler;
import org.springframework.stereotype.Component;
import tools.jackson.databind.ObjectMapper;

import java.io.IOException;

@Component
@RequiredArgsConstructor
public class RestSecurityExceptionHandler implements AuthenticationEntryPoint, AccessDeniedHandler {

    private final ObjectMapper objectMapper;

    @Override
    public void commence(
            HttpServletRequest request,
            HttpServletResponse response,
            AuthenticationException authException
    ) throws IOException {
        writeUnauthorized(request, response, "Authentication is required to access this resource");
    }

    @Override
    public void handle(
            HttpServletRequest request,
            HttpServletResponse response,
            AccessDeniedException accessDeniedException
    ) throws IOException {
        writeForbidden(request, response, "You do not have permission to perform this operation", "AUTH_FORBIDDEN");
    }

    public void writeUnauthorized(HttpServletRequest request, HttpServletResponse response, String message) throws IOException {
        writeError(request, response, HttpStatus.UNAUTHORIZED, message, "AUTH_UNAUTHORIZED");
    }

    public void writeTokenError(HttpServletRequest request, HttpServletResponse response, String message, String errorCode) throws IOException {
        writeError(request, response, HttpStatus.UNAUTHORIZED, message, errorCode);
    }

    public void writeForbidden(HttpServletRequest request, HttpServletResponse response, String message, String errorCode) throws IOException {
        writeError(request, response, HttpStatus.FORBIDDEN, message, errorCode);
    }

    private void writeError(
            HttpServletRequest request,
            HttpServletResponse response,
            HttpStatus status,
            String message,
            String errorCode
    ) throws IOException {
        response.setStatus(status.value());
        response.setContentType(MediaType.APPLICATION_JSON_VALUE);
        String traceId = MDC.get(SecurityConstants.MDC_TRACE_ID);
        ApiResponse<Void> body = ApiResponse.error(
                message,
                request.getRequestURI(),
                (traceId == null || traceId.isBlank()) ? "unavailable" : traceId,
                errorCode
        );
        objectMapper.writeValue(response.getOutputStream(), body);
    }
}
