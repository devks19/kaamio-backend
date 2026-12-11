package com.gateway.main.shared.response;

import com.gateway.main.shared.constants.GatewayConstants;
import com.gateway.main.shared.exception.ErrorCode;
import lombok.RequiredArgsConstructor;
import org.springframework.core.io.buffer.DataBuffer;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.server.reactive.ServerHttpResponse;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ServerWebExchange;
import reactor.core.publisher.Mono;
import tools.jackson.databind.ObjectMapper;

import java.nio.charset.StandardCharsets;

@Component
@RequiredArgsConstructor
public class GatewayErrorResponseWriter {

    private final ObjectMapper objectMapper;

    public Mono<Void> writeError(ServerWebExchange exchange, ErrorCode errorCode, String message) {
        return writeError(exchange, errorCode.getHttpStatus(), errorCode.getCode(), message);
    }

    public Mono<Void> writeError(ServerWebExchange exchange, HttpStatus status, String errorCode, String message) {
        ServerHttpResponse response = exchange.getResponse();
        if (response.isCommitted()) {
            return Mono.empty();
        }

        if (status == HttpStatus.NO_CONTENT) {
            response.setStatusCode(status);
            return response.setComplete();
        }

        String traceId = resolveTraceId(exchange);
        String originalPath = resolveOriginalPath(exchange);

        response.setStatusCode(status);
        response.getHeaders().setContentType(MediaType.APPLICATION_JSON);
        response.getHeaders().set(GatewayConstants.HEADER_TRACE_ID, traceId);
        response.getHeaders().set(GatewayConstants.HEADER_CORRELATION_ID, resolveCorrelationId(exchange, traceId));

        ApiResponse<Void> payload = ApiResponse.error(message, originalPath, traceId, errorCode);
        byte[] bytes;
        try {
            bytes = objectMapper.writeValueAsBytes(payload);
        } catch (Exception ex) {
            String fallback = "{\"isError\":true,\"message\":\"Gateway error\",\"data\":null,\"metadata\":{\"errorCode\":\""
                    + errorCode + "\",\"traceId\":\"" + traceId + "\"}}";
            bytes = fallback.getBytes(StandardCharsets.UTF_8);
        }

        DataBuffer buffer = response.bufferFactory().wrap(bytes);
        return response.writeWith(Mono.just(buffer));
    }

    public String resolveTraceId(ServerWebExchange exchange) {
        Object attr = exchange.getAttribute(GatewayConstants.ATTR_TRACE_ID);
        if (attr instanceof String s && !s.isBlank()) {
            return s;
        }
        String header = exchange.getRequest().getHeaders().getFirst(GatewayConstants.HEADER_TRACE_ID);
        return (header != null && !header.isBlank()) ? header : "unavailable";
    }

    public String resolveCorrelationId(ServerWebExchange exchange, String fallback) {
        Object attr = exchange.getAttribute(GatewayConstants.ATTR_CORRELATION_ID);
        if (attr instanceof String s && !s.isBlank()) {
            return s;
        }
        String header = exchange.getRequest().getHeaders().getFirst(GatewayConstants.HEADER_CORRELATION_ID);
        return (header != null && !header.isBlank()) ? header : fallback;
    }

    public String resolveOriginalPath(ServerWebExchange exchange) {
        Object attr = exchange.getAttribute(GatewayConstants.ATTR_ORIGINAL_PATH);
        if (attr instanceof String s && !s.isBlank()) {
            return s;
        }
        return exchange.getRequest().getURI().getRawPath();
    }
}
