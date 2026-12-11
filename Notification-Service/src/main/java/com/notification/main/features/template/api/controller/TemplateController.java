package com.notification.main.features.template.api.controller;

import com.notification.main.features.notification.domain.enums.NotificationCategory;
import com.notification.main.features.notification.domain.enums.NotificationChannel;
import com.notification.main.features.template.api.dto.request.CreateTemplateRequest;
import com.notification.main.features.template.api.dto.request.PreviewTemplateRequest;
import com.notification.main.features.template.api.dto.request.UpdateTemplateRequest;
import com.notification.main.features.template.api.dto.request.UpdateTemplateStatusRequest;
import com.notification.main.features.template.api.dto.response.TemplatePreviewResponse;
import com.notification.main.features.template.api.dto.response.TemplateResponse;
import com.notification.main.features.template.api.dto.response.TemplateVersionResponse;
import com.notification.main.features.template.application.service.TemplateManagementService;
import com.notification.main.shared.response.ApiResponse;
import com.notification.main.shared.response.ResponseFactory;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

@RestController
@RequestMapping("/api/v1/templates")
@RequiredArgsConstructor
public class TemplateController {

    private final TemplateManagementService templateService;
    private final ResponseFactory responseFactory;

    @PostMapping
    @PreAuthorize("@authz.hasPermission(authentication, T(com.notification.main.shared.constants.SecurityConstants).PERMISSION_TEMPLATE_WRITE)")
    public ResponseEntity<ApiResponse<TemplateResponse>> createTemplate(
            @Valid @RequestBody CreateTemplateRequest body,
            Authentication authentication,
            HttpServletRequest request
    ) {
        return responseFactory.created(
                "Notification template created successfully",
                templateService.createTemplate(body, authentication),
                request
        );
    }

    @PutMapping("/{templateCode}")
    @PreAuthorize("@authz.hasPermission(authentication, T(com.notification.main.shared.constants.SecurityConstants).PERMISSION_TEMPLATE_WRITE)")
    public ResponseEntity<ApiResponse<TemplateResponse>> updateTemplate(
            @PathVariable String templateCode,
            @Valid @RequestBody UpdateTemplateRequest body,
            Authentication authentication,
            HttpServletRequest request
    ) {
        return responseFactory.ok(
                "Notification template updated successfully",
                templateService.updateTemplate(templateCode, body, authentication),
                request
        );
    }

    @GetMapping("/{templateCode}")
    @PreAuthorize("@authz.hasPermission(authentication, T(com.notification.main.shared.constants.SecurityConstants).PERMISSION_TEMPLATE_READ)")
    public ResponseEntity<ApiResponse<TemplateResponse>> getTemplate(
            @PathVariable String templateCode,
            HttpServletRequest request
    ) {
        return responseFactory.ok(
                "Notification template retrieved successfully",
                templateService.getTemplate(templateCode),
                request
        );
    }

    @GetMapping("/{templateCode}/versions")
    @PreAuthorize("@authz.hasPermission(authentication, T(com.notification.main.shared.constants.SecurityConstants).PERMISSION_TEMPLATE_READ)")
    public ResponseEntity<ApiResponse<List<TemplateVersionResponse>>> listVersions(
            @PathVariable String templateCode,
            HttpServletRequest request
    ) {
        return responseFactory.ok(
                "Template versions retrieved successfully",
                templateService.listVersions(templateCode),
                request
        );
    }

    @GetMapping
    @PreAuthorize("@authz.hasPermission(authentication, T(com.notification.main.shared.constants.SecurityConstants).PERMISSION_TEMPLATE_READ)")
    public ResponseEntity<ApiResponse<List<TemplateResponse>>> listTemplates(
            @RequestParam(defaultValue = "false") boolean activeOnly,
            @RequestParam(required = false) NotificationChannel channel,
            @RequestParam(required = false) NotificationCategory category,
            @RequestParam(required = false) String search,
            Pageable pageable,
            HttpServletRequest request
    ) {
        Page<TemplateResponse> page = templateService.searchTemplates(activeOnly, channel, category, search, pageable);
        return responseFactory.paged("Notification templates retrieved successfully", page, request);
    }

    @PostMapping("/{templateCode}/preview")
    @PreAuthorize("@authz.hasPermission(authentication, T(com.notification.main.shared.constants.SecurityConstants).PERMISSION_TEMPLATE_READ)")
    public ResponseEntity<ApiResponse<TemplatePreviewResponse>> previewTemplate(
            @PathVariable String templateCode,
            @Valid @RequestBody(required = false) PreviewTemplateRequest body,
            HttpServletRequest request
    ) {
        return responseFactory.ok(
                "Notification template rendered preview successfully",
                templateService.previewTemplate(templateCode, body),
                request
        );
    }

    @PatchMapping("/{templateCode}/status")
    @PreAuthorize("@authz.hasPermission(authentication, T(com.notification.main.shared.constants.SecurityConstants).PERMISSION_TEMPLATE_WRITE)")
    public ResponseEntity<ApiResponse<TemplateResponse>> updateTemplateStatus(
            @PathVariable String templateCode,
            @Valid @RequestBody UpdateTemplateStatusRequest body,
            HttpServletRequest request
    ) {
        return responseFactory.ok(
                "Notification template status updated successfully",
                templateService.updateTemplateStatus(templateCode, body),
                request
        );
    }
}
