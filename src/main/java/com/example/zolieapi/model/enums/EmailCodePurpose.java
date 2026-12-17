package com.example.zolieapi.model.enums;

import com.example.zolieapi.common.LowercaseEnumConverter;
import jakarta.persistence.Converter;

public enum EmailCodePurpose {
    LOGIN,
    RESET_PASSWORD,
    VERIFY_EMAIL;

    @Converter(autoApply = true)
    public static class JpaConverter extends LowercaseEnumConverter<EmailCodePurpose> {
        public JpaConverter() {
            super(EmailCodePurpose.class);
        }
    }
}
