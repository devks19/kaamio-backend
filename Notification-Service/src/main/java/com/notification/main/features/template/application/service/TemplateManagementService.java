package com.notification.main.features.template.application.service;

import com.notification.main.features.notification.domain.enums.NotificationCategory;
import com.notification.main.features.notification.domain.enums.NotificationChannel;
import com.notification.main.features.template.api.dto.request.CreateTemplateRequest;
import com.notification.main.features.template.api.dto.request.PreviewTemplateRequest;
import com.notification.main.features.template.api.dto.request.UpdateTemplateRequest;
import com.notification.main.features.template.api.dto.request.UpdateTemplateStatusRequest;
import com.notification.main.features.template.api.dto.response.TemplatePreviewResponse;
import com.notification.main.features.template.api.dto.response.TemplateResponse;
import com.notification.main.features.template.api.dto.response.TemplateVersionResponse;
import com.notification.main.features.template.domain.policy.SafeTemplateRenderer;
import com.notification.main.features.template.infrastructure.persistence.entity.NotificationTemplateEntity;
import com.notification.main.features.template.infrastructure.persistence.entity.NotificationTemplateVersionEntity;
import com.notification.main.features.template.infrastructure.persistence.repository.JpaNotificationTemplateRepository;
import com.notification.main.features.template.infrastructure.persistence.repository.JpaNotificationTemplateVersionRepository;
import com.notification.main.infrastructure.cache.TwoLevelCacheService;
import com.notification.main.infrastructure.config.NotificationProperties;
import com.notification.main.infrastructure.security.AuthenticatedUser;
import com.notification.main.shared.constants.CacheConstants;
import com.notification.main.shared.exception.ConflictException;
import com.notification.main.shared.exception.ErrorCode;
import com.notification.main.shared.exception.ResourceNotFoundException;
import com.notification.main.shared.exception.ValidationException;
import lombok.RequiredArgsConstructor;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

@Service
@RequiredArgsConstructor
public class TemplateManagementService {

    private final JpaNotificationTemplateRepository templateRepository;
    private final JpaNotificationTemplateVersionRepository versionRepository;
    private final TwoLevelCacheService cacheService;
    private final NotificationProperties properties;

    @Transactional
    public TemplateResponse createTemplate(CreateTemplateRequest request, Authentication authentication) {
        String code = request.code().trim().toUpperCase(Locale.ROOT);
        if (templateRepository.existsByCodeIgnoreCase(code)) {
            throw new ConflictException(ErrorCode.TEMPLATE_ALREADY_EXISTS, "Template code already exists: " + code);
        }
        SafeTemplateRenderer.validateTemplateSyntax(request.subjectTemplate(), request.bodyTemplate());
        if (request.channel() == NotificationChannel.EMAIL
                && (request.subjectTemplate() == null || request.subjectTemplate().isBlank())) {
            throw new ValidationException("Email templates require a non-blank subjectTemplate");
        }

        Set<String> allVars = mergeVariables(request.requiredVariables(), request.subjectTemplate(), request.bodyTemplate());

        NotificationTemplateEntity template = new NotificationTemplateEntity();
        template.setId(UUID.randomUUID());
        template.setCode(code);
        template.setName(request.name().trim());
        template.setChannel(request.channel());
        template.setCategory(request.category());
        template.setDescription(trimToNull(request.description()));
        template.setActiveVersion(1);
        template.setActive(request.active() == null || request.active());

        NotificationTemplateEntity savedTemplate;
        try {
            savedTemplate = templateRepository.saveAndFlush(template);
        } catch (DataIntegrityViolationException ex) {
            throw new ConflictException(ErrorCode.TEMPLATE_ALREADY_EXISTS, "Template code already exists: " + code);
        }

        NotificationTemplateVersionEntity ver = new NotificationTemplateVersionEntity();
        ver.setId(UUID.randomUUID());
        ver.setTemplateId(savedTemplate.getId());
        ver.setVersionNumber(1);
        ver.setSubjectTemplate(trimToNull(request.subjectTemplate()));
        ver.setBodyTemplate(request.bodyTemplate());
        ver.setRequiredVariables(String.join(",", allVars));
        ver.setActive(savedTemplate.isActive());
        ver.setCreatedBy(extractActorUserId(authentication));
        NotificationTemplateVersionEntity savedVersion = versionRepository.saveAndFlush(ver);

        evictTemplateCache(code);
        return TemplateResponse.from(savedTemplate, savedVersion);
    }

    @Transactional
    public TemplateResponse updateTemplate(String rawCode, UpdateTemplateRequest request, Authentication authentication) {
        String code = normalizeCode(rawCode);
        NotificationTemplateEntity template = findTemplateOrThrow(code);
        if (request.version() != null && !request.version().equals(template.getVersion())) {
            throw new ConflictException(ErrorCode.DATA_CONFLICT, "Template was modified concurrently");
        }
        SafeTemplateRenderer.validateTemplateSyntax(request.subjectTemplate(), request.bodyTemplate());
        if (template.getChannel() == NotificationChannel.EMAIL
                && (request.subjectTemplate() == null || request.subjectTemplate().isBlank())) {
            throw new ValidationException("Email templates require a non-blank subjectTemplate");
        }

        int nextVer = versionRepository.findTopByTemplateIdOrderByVersionNumberDesc(template.getId())
                .map(v -> v.getVersionNumber() + 1)
                .orElse(1);

        Set<String> allVars = mergeVariables(request.requiredVariables(), request.subjectTemplate(), request.bodyTemplate());

        NotificationTemplateVersionEntity ver = new NotificationTemplateVersionEntity();
        ver.setId(UUID.randomUUID());
        ver.setTemplateId(template.getId());
        ver.setVersionNumber(nextVer);
        ver.setSubjectTemplate(trimToNull(request.subjectTemplate()));
        ver.setBodyTemplate(request.bodyTemplate());
        ver.setRequiredVariables(String.join(",", allVars));
        boolean activate = request.activateNewVersion() == null || request.activateNewVersion();
        ver.setActive(activate);
        ver.setCreatedBy(extractActorUserId(authentication));
        NotificationTemplateVersionEntity savedVersion = versionRepository.saveAndFlush(ver);

        template.setName(request.name().trim());
        template.setDescription(trimToNull(request.description()));
        if (activate) {
            template.setActiveVersion(nextVer);
        }
        NotificationTemplateEntity savedTemplate = templateRepository.saveAndFlush(template);

        evictTemplateCache(code);
        return TemplateResponse.from(savedTemplate, savedVersion);
    }

    @Transactional
    public TemplateResponse updateTemplateStatus(String rawCode, UpdateTemplateStatusRequest request) {
        String code = normalizeCode(rawCode);
        NotificationTemplateEntity template = findTemplateOrThrow(code);
        if (request.version() != null && !request.version().equals(template.getVersion())) {
            throw new ConflictException(ErrorCode.DATA_CONFLICT, "Template was modified concurrently");
        }

        int targetVersionNum = request.activateVersionNumber() != null
                ? request.activateVersionNumber()
                : template.getActiveVersion();

        NotificationTemplateVersionEntity versionEntity = versionRepository
                .findByTemplateIdAndVersionNumber(template.getId(), targetVersionNum)
                .orElseThrow(() -> new ResourceNotFoundException(
                        ErrorCode.TEMPLATE_NOT_FOUND, "Template version " + targetVersionNum + " not found"
                ));

        template.setActive(request.active());
        if (request.activateVersionNumber() != null) {
            template.setActiveVersion(targetVersionNum);
        }
        versionEntity.setActive(request.active());
        versionRepository.saveAndFlush(versionEntity);
        NotificationTemplateEntity saved = templateRepository.saveAndFlush(template);

        evictTemplateCache(code);
        return TemplateResponse.from(saved, versionEntity);
    }

    @Transactional(readOnly = true)
    public TemplateResponse getTemplate(String rawCode) {
        String code = normalizeCode(rawCode);
        NotificationTemplateEntity template = findTemplateOrThrow(code);
        NotificationTemplateVersionEntity activeVer = versionRepository
                .findByTemplateIdAndVersionNumber(template.getId(), template.getActiveVersion())
                .orElse(null);
        return TemplateResponse.from(template, activeVer);
    }

    @Transactional(readOnly = true)
    public List<TemplateVersionResponse> listVersions(String rawCode) {
        NotificationTemplateEntity template = findTemplateOrThrow(normalizeCode(rawCode));
        return versionRepository.findByTemplateIdOrderByVersionNumberDesc(template.getId())
                .stream()
                .map(TemplateVersionResponse::from)
                .toList();
    }

    @Transactional(readOnly = true)
    public Page<TemplateResponse> searchTemplates(
            boolean activeOnly,
            NotificationChannel channel,
            NotificationCategory category,
            String search,
            Pageable pageable
    ) {
        String cleanSearch = trimToNull(search);
        boolean hasSearch = cleanSearch != null;
        String pattern = hasSearch ? "%" + cleanSearch.toLowerCase(Locale.ROOT) + "%" : "";

        Pageable bounded = PageRequest.of(
                Math.max(pageable.getPageNumber(), 0),
                Math.min(Math.max(pageable.getPageSize(), 1), 100),
                Sort.by(Sort.Direction.ASC, "code")
        );

        return templateRepository.searchTemplates(
                activeOnly,
                channel != null,
                channel != null ? channel : NotificationChannel.EMAIL,
                category != null,
                category != null ? category : NotificationCategory.TRANSACTIONAL,
                hasSearch,
                pattern,
                bounded
        ).map(t -> TemplateResponse.from(t,
                versionRepository.findByTemplateIdAndVersionNumber(t.getId(), t.getActiveVersion()).orElse(null)));
    }

    @Transactional(readOnly = true)
    public TemplatePreviewResponse previewTemplate(String rawCode, PreviewTemplateRequest request) {
        String code = normalizeCode(rawCode);
        NotificationTemplateEntity template = findTemplateOrThrow(code);
        int targetVersion = (request != null && request.versionNumber() != null)
                ? request.versionNumber()
                : template.getActiveVersion();

        NotificationTemplateVersionEntity versionEntity = versionRepository
                .findByTemplateIdAndVersionNumber(template.getId(), targetVersion)
                .orElseThrow(() -> new ResourceNotFoundException(
                        ErrorCode.TEMPLATE_NOT_FOUND, "Template version " + targetVersion + " not found"
                ));

        Set<String> reqVars = TemplateResponse.parseVariables(versionEntity.getRequiredVariables());
        Map<String, Object> vars = request != null && request.variables() != null ? request.variables() : Map.of();
        boolean htmlEscape = request != null && Boolean.TRUE.equals(request.htmlEscape());

        String renderedSubject = versionEntity.getSubjectTemplate() != null
                ? SafeTemplateRenderer.render(versionEntity.getSubjectTemplate(), reqVars, vars, false)
                : null;
        String renderedBody = SafeTemplateRenderer.render(versionEntity.getBodyTemplate(), reqVars, vars, htmlEscape);

        return new TemplatePreviewResponse(
                template.getCode(),
                versionEntity.getVersionNumber(),
                template.getChannel(),
                renderedSubject,
                renderedBody
        );
    }

    @Transactional(readOnly = true)
    public RenderedTemplateResult resolveAndRenderActive(
            String rawCode,
            NotificationChannel expectedChannel,
            Map<String, Object> variables
    ) {
        String code = normalizeCode(rawCode);
        CachedTemplateSnapshot snapshot = cacheService.getOrLoad(
                CacheConstants.TEMPLATE_PREFIX + code,
                CachedTemplateSnapshot.class,
                properties.getCache().getTemplateTtl(),
                properties.getCache().getJitterSeconds(),
                () -> {
                    NotificationTemplateEntity template = findTemplateOrThrow(code);
                    NotificationTemplateVersionEntity ver = versionRepository
                            .findByTemplateIdAndVersionNumber(template.getId(), template.getActiveVersion())
                            .orElseThrow(() -> new ResourceNotFoundException(
                                    ErrorCode.TEMPLATE_NOT_FOUND,
                                    "Active version missing for template " + code
                            ));
                    return new CachedTemplateSnapshot(
                            template.getId(),
                            template.getCode(),
                            template.getChannel(),
                            template.getCategory(),
                            template.getActiveVersion(),
                            template.isActive() && ver.isActive(),
                            ver.getSubjectTemplate(),
                            ver.getBodyTemplate(),
                            TemplateResponse.parseVariables(ver.getRequiredVariables())
                    );
                }
        );

        if (!snapshot.active()) {
            throw new ConflictException(ErrorCode.TEMPLATE_INACTIVE, "Notification template is inactive: " + code);
        }
        if (expectedChannel != null && snapshot.channel() != expectedChannel) {
            throw new ValidationException(
                    "Template " + code + " belongs to channel " + snapshot.channel() + ", not " + expectedChannel
            );
        }

        String subject = snapshot.subjectTemplate() != null
                ? SafeTemplateRenderer.render(snapshot.subjectTemplate(), snapshot.requiredVariables(), variables, false)
                : null;
        String body = SafeTemplateRenderer.render(snapshot.bodyTemplate(), snapshot.requiredVariables(), variables, false);

        return new RenderedTemplateResult(
                snapshot.templateId(),
                snapshot.code(),
                snapshot.activeVersion(),
                snapshot.category(),
                subject,
                body
        );
    }

    private NotificationTemplateEntity findTemplateOrThrow(String code) {
        return templateRepository.findByCodeIgnoreCase(code)
                .orElseThrow(() -> new ResourceNotFoundException(
                        ErrorCode.TEMPLATE_NOT_FOUND,
                        "Notification template not found: " + code
                ));
    }

    private void evictTemplateCache(String code) {
        cacheService.evict(CacheConstants.TEMPLATE_PREFIX + code);
    }

    private String normalizeCode(String raw) {
        return raw.trim().toUpperCase(Locale.ROOT);
    }

    private Set<String> mergeVariables(Set<String> declared, String subjectTemplate, String bodyTemplate) {
        Set<String> vars = new LinkedHashSet<>(SafeTemplateRenderer.extractVariables(subjectTemplate, bodyTemplate));
        if (declared != null) {
            declared.stream().map(String::trim).filter(s -> !s.isEmpty()).forEach(vars::add);
        }
        return Set.copyOf(vars);
    }

    private UUID extractActorUserId(Authentication authentication) {
        if (authentication != null && authentication.getPrincipal() instanceof AuthenticatedUser user) {
            return user.userId();
        }
        return null;
    }

    private String trimToNull(String val) {
        if (val == null) return null;
        String trimmed = val.trim();
        return trimmed.isEmpty() ? null : trimmed;
    }

    public record CachedTemplateSnapshot(
            UUID templateId,
            String code,
            NotificationChannel channel,
            NotificationCategory category,
            int activeVersion,
            boolean active,
            String subjectTemplate,
            String bodyTemplate,
            Set<String> requiredVariables
    ) {
    }

    public record RenderedTemplateResult(
            UUID templateId,
            String templateCode,
            int templateVersion,
            NotificationCategory category,
            String renderedSubject,
            String renderedBody
    ) {
    }
}
