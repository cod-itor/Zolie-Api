package com.example.zolieapi.model.enums;

import com.example.zolieapi.common.LowercaseEnumConverter;
import jakarta.persistence.Converter;

public enum GroupRole {
    OWNER,
    ADMIN,
    MEMBER;

    @Converter(autoApply = true)
    public static class JpaConverter extends LowercaseEnumConverter<GroupRole> {
        public JpaConverter() {
            super(GroupRole.class);
        }
    }
}
