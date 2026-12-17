package com.example.zolieapi.service;

public interface EmailService {

    void send(EmailMessage message);

    record EmailMessage(String to, String subject, String text, String html) {
    }
}
