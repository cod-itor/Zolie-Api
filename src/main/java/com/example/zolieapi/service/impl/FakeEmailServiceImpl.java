package com.example.zolieapi.service.impl;

import com.example.zolieapi.service.EmailService;
import lombok.extern.slf4j.Slf4j;

@Slf4j
public class FakeEmailServiceImpl implements EmailService {

    @Override
    public void send(EmailMessage message) {
        log.info("Email not sent (RESEND_API_KEY is empty). To {}: {}", message.to(), message.subject());
    }
}
