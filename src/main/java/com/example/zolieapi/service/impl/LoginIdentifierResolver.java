package com.example.zolieapi.service.impl;

import com.example.zolieapi.model.User;
import com.example.zolieapi.repository.UserRepository;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

@Component
@RequiredArgsConstructor
public class LoginIdentifierResolver {

    private static final List<String> INTERNAL_DOMAINS = List.of("@phone.zolie.app", "@dev.zolie.local");

    private final UserRepository userRepository;

    public String normalize(String identifier) {
        String trimmed = identifier.trim().toLowerCase(Locale.ROOT);
        return trimmed.contains("@") && !trimmed.startsWith("@") ? trimmed : trimmed.replaceFirst("^@", "");
    }

    public boolean isEmail(String identifier) {
        return normalize(identifier).contains("@");
    }

    @Transactional(readOnly = true)
    public Optional<String> emailFor(String identifier) {
        String normalized = normalize(identifier);
        Optional<String> email = normalized.contains("@")
                ? Optional.of(normalized)
                : userRepository.findByUsername(normalized).map(User::getEmail).map(value -> value.toLowerCase(Locale.ROOT));
        return email.filter(value -> INTERNAL_DOMAINS.stream().noneMatch(value::endsWith));
    }

    public boolean isInternal(String email) {
        return INTERNAL_DOMAINS.stream().anyMatch(email::endsWith);
    }
}
