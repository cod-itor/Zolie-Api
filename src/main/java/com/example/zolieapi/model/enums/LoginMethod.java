package com.example.zolieapi.model.enums;

import com.example.zolieapi.common.LowercaseEnumConverter;
import jakarta.persistence.Converter;

public enum LoginMethod {
    PASSWORD,
    EMAIL_CODE,
    DEVICE;

    @Converter(autoApply = true)
    public static class JpaConverter extends LowercaseEnumConverter<LoginMethod> {
        public JpaConverter() {
            super(LoginMethod.class);
        }
    }
}
