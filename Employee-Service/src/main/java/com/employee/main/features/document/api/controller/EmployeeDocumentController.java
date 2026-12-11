package com.employee.main.features.document.api.controller;

import com.employee.main.features.document.api.dto.request.ConfirmDocumentRequest;
import com.employee.main.features.document.api.dto.request.UploadUrlRequest;
import com.employee.main.features.document.api.dto.response.DocumentDownloadUrlResponse;
import com.employee.main.features.document.api.dto.response.EmployeeDocumentResponse;
import com.employee.main.features.document.api.dto.response.UploadUrlResponse;
import com.employee.main.features.document.application.service.EmployeeDocumentService;
import com.employee.main.infrastructure.security.AuthenticatedUser;
import com.employee.main.shared.response.ApiResponse;
import com.employee.main.shared.response.ResponseFactory;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.UUID;

@RestController
@RequestMapping("/api/v1/employees/{employeeId}/documents")
@RequiredArgsConstructor
@Tag(name = "Employee Documents (S3)", description = "Presigned AWS S3 upload/download URLs and metadata lifecycle for employee documents.")
@SecurityRequirement(name = "bearerAuth")
public class EmployeeDocumentController {

    private final EmployeeDocumentService documentService;
    private final ResponseFactory responseFactory;

    @PostMapping("/upload-url")
    @PreAuthorize("@authz.canAccessEmployee(authentication, #employeeId, T(com.employee.main.shared.constants.SecurityConstants).PERMISSION_DOCUMENT_WRITE)")
    @Operation(summary = "Request presigned S3 upload URL", description = "Validates file metadata and generates a short-lived S3 PUT presigned URL with required headers.")
    public ResponseEntity<ApiResponse<UploadUrlResponse>> initiateUpload(
            @Parameter(description = "Employee UUID") @PathVariable UUID employeeId,
            @AuthenticationPrincipal AuthenticatedUser principal,
            @Valid @RequestBody UploadUrlRequest body,
            HttpServletRequest request
    ) {
        UUID actorId = principal != null ? principal.userId() : null;
        return responseFactory.created(
                "Presigned upload URL generated successfully",
                documentService.initiateUpload(employeeId, body, actorId),
                request
        );
    }

    @PostMapping
    @PreAuthorize("@authz.canAccessEmployee(authentication, #employeeId, T(com.employee.main.shared.constants.SecurityConstants).PERMISSION_DOCUMENT_WRITE)")
    @Operation(summary = "Confirm S3 document upload", description = "Verifies uploaded S3 object metadata/checksum and marks document metadata active (optionally replacing an older document).")
    public ResponseEntity<ApiResponse<EmployeeDocumentResponse>> confirmUpload(
            @Parameter(description = "Employee UUID") @PathVariable UUID employeeId,
            @AuthenticationPrincipal AuthenticatedUser principal,
            @Valid @RequestBody ConfirmDocumentRequest body,
            HttpServletRequest request
    ) {
        UUID actorId = principal != null ? principal.userId() : null;
        return responseFactory.created(
                "Employee document confirmed successfully",
                documentService.confirmUpload(employeeId, body, actorId),
                request
        );
    }

    @GetMapping
    @PreAuthorize("@authz.canAccessEmployee(authentication, #employeeId, T(com.employee.main.shared.constants.SecurityConstants).PERMISSION_DOCUMENT_READ)")
    @Operation(summary = "List employee documents", description = "Retrieves document metadata records stored for an employee (filtering sensitive categories based on permissions).")
    public ResponseEntity<ApiResponse<List<EmployeeDocumentResponse>>> listDocuments(
            @Parameter(description = "Employee UUID") @PathVariable UUID employeeId,
            Authentication authentication,
            HttpServletRequest request
    ) {
        return responseFactory.ok(
                "Employee documents retrieved successfully",
                documentService.listDocuments(employeeId, authentication),
                request
        );
    }

    @GetMapping("/{documentId}/download-url")
    @PreAuthorize("@authz.canAccessEmployee(authentication, #employeeId, T(com.employee.main.shared.constants.SecurityConstants).PERMISSION_DOCUMENT_READ)")
    @Operation(summary = "Generate presigned S3 download URL", description = "Generates a short-lived GET presigned URL for an employee document.")
    public ResponseEntity<ApiResponse<DocumentDownloadUrlResponse>> generateDownloadUrl(
            @Parameter(description = "Employee UUID") @PathVariable UUID employeeId,
            @Parameter(description = "Document UUID") @PathVariable UUID documentId,
            Authentication authentication,
            HttpServletRequest request
    ) {
        return responseFactory.ok(
                "Presigned download URL generated successfully",
                documentService.generateDownloadUrl(employeeId, documentId, authentication),
                request
        );
    }

    @DeleteMapping("/{documentId}")
    @PreAuthorize("@authz.canAccessEmployee(authentication, #employeeId, T(com.employee.main.shared.constants.SecurityConstants).PERMISSION_DOCUMENT_WRITE)")
    @Operation(summary = "Delete employee document", description = "Marks document metadata deleted, schedules/executes object cleanup, and returns HTTP 204.")
    public ResponseEntity<Void> deleteDocument(
            @Parameter(description = "Employee UUID") @PathVariable UUID employeeId,
            @Parameter(description = "Document UUID") @PathVariable UUID documentId,
            @AuthenticationPrincipal AuthenticatedUser principal
    ) {
        UUID actorId = principal != null ? principal.userId() : null;
        documentService.deleteDocument(employeeId, documentId, actorId);
        return responseFactory.noContent();
    }
}
