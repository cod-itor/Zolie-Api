package com.example.zolieapi.model.enums;

import com.example.zolieapi.common.LowercaseEnumConverter;
import jakarta.persistence.Converter;

public enum DataExportStatus {
    QUEUED,
    RUNNING,
    READY,
    FAILED,
    EXPIRED;

    @Converter(autoApply = true)
    public static class JpaConverter extends LowercaseEnumConverter<DataExportStatus> {
        public JpaConverter() {
            super(DataExportStatus.class);
        }
    }
}
