package com.core.main.infrastructure.idempotency;

import com.core.main.shared.exception.ConflictException;
import com.core.main.shared.exception.ErrorCode;
import com.core.main.shared.exception.ValidationException;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.ObjectMapper;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.HexFormat;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Supplier;

@Service
public class IdempotencyService {

    private static final Duration DEFAULT_TTL = Duration.ofHours(24);

    private final JpaIdempotencyRecordRepository repository;
    private final ObjectMapper objectMapper;
    private final TransactionTemplate transactionTemplate;
    private final TransactionTemplate requiresNewReadTemplate;
    private final Clock clock;

    public IdempotencyService(
            JpaIdempotencyRecordRepository repository,
            ObjectMapper objectMapper,
            PlatformTransactionManager transactionManager,
            Clock clock
    ) {
        this.repository = repository;
        this.objectMapper = objectMapper;
        this.transactionTemplate = new TransactionTemplate(transactionManager);
        this.requiresNewReadTemplate = new TransactionTemplate(transactionManager);
        this.requiresNewReadTemplate.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
        this.requiresNewReadTemplate.setReadOnly(true);
        this.clock = clock;
    }

    public <T> Optional<ExecutionResult<T>> findReplayable(
            String scope,
            String idempotencyKey,
            Object requestPayload,
            Class<T> responseType
    ) {
        if (idempotencyKey == null || idempotencyKey.isBlank()) {
            return Optional.empty();
        }
        String trimmedKey = idempotencyKey.trim();
        String requestHash = hashRequest(requestPayload);
        Optional<ExecutionResult<T>> res = requiresNewReadTemplate.execute(tx ->
                findExistingAndValidate(scope, trimmedKey, requestHash, responseType)
        );
        return res != null ? res : Optional.empty();
    }

    public <T> ExecutionResult<T> execute(
            String scope,
            String idempotencyKey,
            Object requestPayload,
            Class<T> responseType,
            Supplier<IdempotentOperation<T>> action
    ) {
        if (idempotencyKey == null || idempotencyKey.isBlank()) {
            IdempotentOperation<T> direct = transactionTemplate.execute(tx -> action.get());
            return new ExecutionResult<>(direct.body(), direct.httpStatus(), false);
        }

        String trimmedKey = idempotencyKey.trim();
        if (trimmedKey.length() > 128) {
            throw new ValidationException("Idempotency-Key must not exceed 128 characters");
        }
        String requestHash = hashRequest(requestPayload);

        Optional<ExecutionResult<T>> existingBefore = requiresNewReadTemplate.execute(tx ->
                findExistingAndValidate(scope, trimmedKey, requestHash, responseType)
        );
        if (existingBefore != null && existingBefore.isPresent()) {
            return existingBefore.get();
        }

        try {
            return transactionTemplate.execute(tx -> {
                Instant now = clock.instant();
                Optional<ExecutionResult<T>> insideExisting = findExistingAndValidate(scope, trimmedKey, requestHash, responseType);
                if (insideExisting.isPresent()) {
                    return insideExisting.get();
                }

                IdempotentOperation<T> created = action.get();
                try {
                    IdempotencyRecordEntity record = new IdempotencyRecordEntity();
                    record.setId(UUID.randomUUID());
                    record.setScope(scope);
                    record.setIdempotencyKey(trimmedKey);
                    record.setRequestHash(requestHash);
                    record.setResourceId(created.resourceId());
                    record.setResponseStatus(created.httpStatus());
                    record.setResponseBody(objectMapper.writeValueAsString(created.body()));
                    record.setExpiresAt(now.plus(DEFAULT_TTL));
                    repository.saveAndFlush(record);
                } catch (DataIntegrityViolationException ex) {
                    throw new IdempotencyRaceException(ex);
                }
                return new ExecutionResult<>(created.body(), created.httpStatus(), false);
            });
        } catch (IdempotencyRaceException ex) {
            Optional<ExecutionResult<T>> concurrentWinner = requiresNewReadTemplate.execute(tx ->
                    findExistingAndValidate(scope, trimmedKey, requestHash, responseType)
            );
            if (concurrentWinner != null && concurrentWinner.isPresent()) {
                return concurrentWinner.get();
            }
            throw new ConflictException(
                    ErrorCode.IDEMPOTENCY_CONFLICT,
                    "Concurrent idempotent request detected; please retry"
            );
        }
    }

    private static final class IdempotencyRaceException extends RuntimeException {
        private IdempotencyRaceException(Throwable cause) {
            super(cause);
        }
    }

    private <T> Optional<ExecutionResult<T>> findExistingAndValidate(
            String scope,
            String key,
            String requestHash,
            Class<T> responseType
    ) {
        Optional<IdempotencyRecordEntity> existingOpt =
                repository.findByScopeAndIdempotencyKeyAndExpiresAtAfter(scope, key, clock.instant());
        if (existingOpt.isEmpty()) {
            return Optional.empty();
        }
        IdempotencyRecordEntity existing = existingOpt.get();
        if (!existing.getRequestHash().equals(requestHash)) {
            throw new ConflictException(
                    ErrorCode.IDEMPOTENCY_CONFLICT,
                    "Idempotency-Key was already used with a different request payload"
            );
        }
        T deserialized = objectMapper.readValue(existing.getResponseBody(), responseType);
        return Optional.of(new ExecutionResult<>(deserialized, existing.getResponseStatus(), true));
    }

    public String hashRequest(Object payload) {
        try {
            String json = objectMapper.writeValueAsString(payload);
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            return HexFormat.of().formatHex(digest.digest(json.getBytes(StandardCharsets.UTF_8)));
        } catch (Exception ex) {
            throw new IllegalStateException("Unable to hash request payload", ex);
        }
    }

    public record IdempotentOperation<T>(UUID resourceId, int httpStatus, T body) {
    }

    public record ExecutionResult<T>(T body, int httpStatus, boolean replayed) {
    }
}
