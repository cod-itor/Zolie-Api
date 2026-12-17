package com.example.zolieapi.common;

import com.example.zolieapi.model.enums.EmailCodePurpose;
import com.example.zolieapi.service.EmailService.EmailMessage;
import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import org.springframework.core.io.ClassPathResource;
import org.springframework.web.util.HtmlUtils;

public final class EmailTemplates {

    private static final ZoneId CAMBODIA = ZoneId.of("Asia/Phnom_Penh");
    private static final DateTimeFormatter CLOCK = DateTimeFormatter.ofPattern("h:mm a", Locale.ENGLISH);
    private static final String TEMPLATE = load("email/code-email.html");

    private EmailTemplates() {
    }

    public record CodeEmail(String to, String name, EmailCodePurpose purpose, String code, Duration validFor,
                            String userAgent, String ip, String logoUrl) {
    }

    public static EmailMessage code(CodeEmail email) {
        Copy copy = copyFor(email.purpose());
        boolean named = email.name() != null && !email.name().isBlank();
        String greeting = named ? copy.greeting().formatted(email.name().strip()) : copy.greeting().formatted("there");
        long minutes = email.validFor().toMinutes();
        String time = ZonedDateTime.now(CAMBODIA).format(CLOCK) + " ICT";
        String subject = "Your Zolie " + copy.subjectWord() + " code: " + email.code();

        Map<String, String> values = new LinkedHashMap<>();
        values.put("subject", escape(subject));
        values.put("preheader", escape(copy.intro() + " It expires in " + minutes + " minutes."));
        values.put("logoUrl", escape(email.logoUrl()));
        values.put("greeting", escape(greeting));
        values.put("intro", escape(copy.intro()));
        values.put("khmer", escape(copy.khmer()));
        values.put("label", escape(copy.label()));
        values.put("minutes", String.valueOf(minutes));
        values.put("code", escape(email.code()));
        values.put("device", escape(device(email.userAgent())));
        values.put("network", escape(network(email.ip())));
        values.put("time", escape(time));
        values.put("notYou", escape(copy.notYou()));
        values.put("email", escape(email.to()));

        String html = TEMPLATE;
        for (Map.Entry<String, String> value : values.entrySet()) {
            html = html.replace("${" + value.getKey() + "}", value.getValue());
        }
        String text = """
                %s

                %s
                %s

                %s (expires in %d minutes)

                Not you? %s Never share this code: Zolie will never ask for it.
                """.formatted(greeting, copy.intro(), copy.khmer(), email.code(), minutes, copy.notYou());
        return new EmailMessage(email.to(), subject, text, html);
    }

    private static Copy copyFor(EmailCodePurpose purpose) {
        return switch (purpose) {
            case LOGIN -> new Copy("login", "LOGIN CODE",
                    "Hey %s, welcome back!",
                    "Here's your code to log in to Zolie.",
                    "នេះជាលេខកូដសម្រាប់ចូលគណនី Zolie របស់អ្នក។",
                    "Ignore this email. Nobody can log in without this code.");
            case RESET_PASSWORD -> new Copy("password reset", "PASSWORD RESET CODE",
                    "Hey %s,",
                    "Here's your code to reset your Zolie password.",
                    "នេះជាលេខកូដសម្រាប់កំណត់ពាក្យសម្ងាត់ Zolie របស់អ្នកឡើងវិញ។",
                    "Ignore this email. Your password stays the same.");
            case VERIFY_EMAIL -> new Copy("verification", "VERIFICATION CODE",
                    "Hey %s, welcome to Zolie!",
                    "Here's your code to verify your email.",
                    "នេះជាលេខកូដសម្រាប់ផ្ទៀងផ្ទាត់អ៊ីមែលរបស់អ្នក។",
                    "Ignore this email. Nothing will happen.");
        };
    }

    private static String device(String userAgent) {
        String agent = userAgent == null ? "" : userAgent.toLowerCase(Locale.ROOT);
        if (agent.contains("android") || agent.contains("okhttp")) {
            return "Android phone";
        }
        if (agent.contains("iphone") || agent.contains("ipad") || agent.contains("cfnetwork")) {
            return "iPhone";
        }
        if (agent.contains("mozilla")) {
            return "web browser";
        }
        return "unknown device";
    }

    private static String network(String ip) {
        if (ip == null || ip.isBlank()) {
            return "unknown network";
        }
        if (ip.contains(":")) {
            String[] groups = ip.split(":");
            return groups.length >= 2 ? "IP " + groups[0] + ":" + groups[1] + ":…" : "IP " + ip;
        }
        String[] parts = ip.split("\\.");
        return parts.length == 4 ? "IP " + parts[0] + "." + parts[1] + ".•.•" : "IP " + ip;
    }

    private static String escape(String value) {
        return HtmlUtils.htmlEscape(value, StandardCharsets.UTF_8.name());
    }

    private static String load(String path) {
        try (InputStream source = new ClassPathResource(path).getInputStream()) {
            return new String(source.readAllBytes(), StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    private record Copy(String subjectWord, String label, String greeting, String intro, String khmer,
                        String notYou) {
    }
}
