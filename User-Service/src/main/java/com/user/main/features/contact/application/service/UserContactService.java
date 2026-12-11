package com.user.main.features.contact.application.service;

import com.user.main.features.contact.api.dto.request.UpdateUserContactRequest;
import com.user.main.features.contact.api.dto.response.UserContactResponse;
import com.user.main.features.contact.infrastructure.persistence.entity.UserContactEntity;
import com.user.main.features.contact.infrastructure.persistence.repository.JpaUserContactRepository;
import com.user.main.features.lifecycle.application.service.UserOutboxService;
import com.user.main.features.profile.application.service.UserProfileService;
import com.user.main.features.profile.infrastructure.persistence.entity.UserProfileEntity;
import com.user.main.infrastructure.security.AuthenticatedUser;
import com.user.main.shared.constants.MessagingConstants;
import com.user.main.shared.exception.ConflictException;
import com.user.main.shared.exception.ErrorCode;
import com.user.main.shared.exception.ResourceNotFoundException;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Instant;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

@Service
@RequiredArgsConstructor
public class UserContactService {

    private final JpaUserContactRepository contactRepository;
    private final UserProfileService profileService;
    private final UserOutboxService outboxService;
    private final Clock clock;

    @Transactional(readOnly = true)
    public UserContactResponse getMyContact(AuthenticatedUser currentUser) {
        UserProfileEntity profile = profileService.findForMutationOrThrow(currentUser.userId());
        UserContactEntity contact = findContactOrThrow(profile.getId());
        return toResponse(currentUser.userId(), profile.getPrimaryEmail(), contact);
    }

    @Transactional
    public UserContactResponse updateMyContact(AuthenticatedUser currentUser, UpdateUserContactRequest request) {
        UserProfileEntity profile = profileService.findForMutationOrThrow(currentUser.userId());
        UserContactEntity contact = findContactOrThrow(profile.getId());

        if (request.expectedVersion() != null && !request.expectedVersion().equals(contact.getVersion())) {
            throw new ConflictException(
                    ErrorCode.DATA_CONFLICT,
                    "Contact details were modified concurrently; reload and retry"
            );
        }

        Instant now = clock.instant();
        contact.setPrimaryPhone(trimToNull(request.primaryPhone()));
        contact.setSecondaryEmail(normalizeEmail(request.secondaryEmail()));
        contact.setSecondaryPhone(trimToNull(request.secondaryPhone()));
        contact.setPreferredContactChannel(request.preferredContactChannel());
        contact.setCity(trimToNull(request.city()));
        contact.setStateRegion(trimToNull(request.stateRegion()));
        contact.setCountryCode(normalizeCountryCode(request.countryCode()));
        contact.setPostalCode(trimToNull(request.postalCode()));
        contact.setUpdatedAt(now);

        UserContactEntity saved = contactRepository.saveAndFlush(contact);
        profileService.recalculateCompletion(profile, saved.getPrimaryPhone(), saved.getCity(), now);

        outboxService.enqueue(
                "UserProfile",
                currentUser.userId(),
                MessagingConstants.EVENT_USER_PROFILE_UPDATED,
                MessagingConstants.ROUTING_USER_PROFILE_UPDATED,
                Map.of(
                        "userId", currentUser.userId(),
                        "contactUpdated", true
                )
        );
        return toResponse(currentUser.userId(), profile.getPrimaryEmail(), saved);
    }

    private UserContactEntity findContactOrThrow(UUID profileId) {
        return contactRepository.findById(profileId)
                .orElseThrow(() -> new ResourceNotFoundException(ErrorCode.USER_NOT_FOUND, "User contact record not found"));
    }

    private UserContactResponse toResponse(UUID authUserId, String primaryEmail, UserContactEntity entity) {
        return new UserContactResponse(
                authUserId,
                primaryEmail,
                entity.getPrimaryPhone(),
                entity.getSecondaryEmail(),
                entity.getSecondaryPhone(),
                entity.getPreferredContactChannel(),
                entity.getCity(),
                entity.getStateRegion(),
                entity.getCountryCode(),
                entity.getPostalCode(),
                entity.getVersion(),
                entity.getUpdatedAt()
        );
    }

    private String normalizeEmail(String email) {
        String trimmed = trimToNull(email);
        return trimmed != null ? trimmed.toLowerCase(Locale.ROOT) : null;
    }

    private String normalizeCountryCode(String code) {
        String trimmed = trimToNull(code);
        return trimmed != null ? trimmed.toUpperCase(Locale.ROOT) : null;
    }

    private String trimToNull(String value) {
        return (value == null || value.isBlank()) ? null : value.trim();
    }
}
