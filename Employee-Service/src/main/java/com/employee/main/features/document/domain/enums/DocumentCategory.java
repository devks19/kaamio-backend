package com.employee.main.features.document.domain.enums;

public enum DocumentCategory {
    PROFILE_PHOTO(false),
    IDENTITY_DOCUMENT(true),
    EDUCATIONAL_CERTIFICATE(false),
    EMPLOYMENT_DOCUMENT(true),
    OTHER(false);

    private final boolean sensitive;

    DocumentCategory(boolean sensitive) {
        this.sensitive = sensitive;
    }

    public boolean isSensitive() {
        return sensitive;
    }
}
