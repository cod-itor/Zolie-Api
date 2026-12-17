package com.example.zolieapi.config;

import com.example.zolieapi.service.EmailService;
import com.example.zolieapi.service.impl.FakeEmailServiceImpl;
import com.example.zolieapi.service.impl.ResendEmailServiceImpl;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
public class EmailConfig {

    @Bean
    public EmailService emailService(ZolieProperties properties) {
        ZolieProperties.Email email = properties.email();
        return email.isConfigured()
                ? new ResendEmailServiceImpl(email.resendApiKey(), email.from())
                : new FakeEmailServiceImpl();
    }
}
