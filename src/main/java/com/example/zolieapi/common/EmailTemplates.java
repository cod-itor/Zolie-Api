package com.example.zolieapi.common;

import com.example.zolieapi.model.enums.EmailCodePurpose;
import com.example.zolieapi.service.EmailService.EmailMessage;
import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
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
    private static final String NOTICE = load("email/notice-email.html");
    private static final DateTimeFormatter DAY = DateTimeFormatter.ofPattern("d MMM yyyy", Locale.ENGLISH);
    private static final String BUTTON = """
              <tr><td class="pad" align="center" style="padding:14px 28px 0 28px;">
                <a href="%s" style="display:inline-block;background:#170B2E;color:#FFFFFF;font-family:'Plus Jakarta Sans', Helvetica, Arial, sans-serif;font-size:14px;font-weight:700;text-decoration:none;padding:12px 22px;border-radius:12px;">%s</a>
              </td></tr>
            """;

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
        values.put("network", escape(Devices.network(email.ip())));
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

    public record DataExportEmail(String to, String name, String downloadUrl, Duration validFor, long sizeBytes,
                                  String logoUrl) {
    }

    public record LoginAlertEmail(String to, String name, String device, String network, Instant at,
                                  String notMeUrl, String logoUrl) {
    }

    public static EmailMessage dataExport(DataExportEmail email) {
        long hours = email.validFor().toHours();
        String subject = "Your Zolie data is ready to download";
        String detail = size(email.sizeBytes()) + " · the link works for " + hours + " hours";
        Notice notice = new Notice(subject, greeting(email.name()),
                "Your copy of your Zolie data is ready.",
                "ឯកសារទិន្នន័យ Zolie របស់អ្នករួចរាល់សម្រាប់ទាញយកហើយ។",
                "DATA DOWNLOAD", "⏱ " + hours + " h", "zolie-data.zip", detail,
                email.downloadUrl(), "Download my data",
                "Not you?", "Change your password now. The file holds your private data, so never share the link.",
                email.to(), email.logoUrl());
        String text = """
                %s

                Your copy of your Zolie data is ready (%s).
                Download it here within %d hours: %s

                Not you? Change your password now. Never share this link.
                """.formatted(notice.greeting(), size(email.sizeBytes()), hours, email.downloadUrl());
        return new EmailMessage(email.to(), subject, text, render(notice));
    }

    public static EmailMessage loginAlert(LoginAlertEmail email) {
        ZonedDateTime at = email.at().atZone(CAMBODIA);
        String subject = "New login on " + email.device();
        String detail = email.network() + " · " + at.format(DAY);
        String noticeText = email.notMeUrl() == null
                ? "Open Zolie, go to Settings > Login activity and tap \"That wasn't me\" to log out everywhere, then reset your password."
                : "Tap \"That wasn't me\" to log out everywhere, then reset your password. If it was you, there is nothing to do.";
        Notice notice = new Notice(subject, greeting(email.name()),
                "We noticed a login to your Zolie account from a new device.",
                "យើងបានឃើញការចូលគណនី Zolie របស់អ្នកពីឧបករណ៍ថ្មី។",
                "NEW LOGIN", at.format(CLOCK) + " ICT", email.device(), detail,
                email.notMeUrl(), "That wasn't me",
                "Not you?", noticeText, email.to(), email.logoUrl());
        String text = """
                %s

                New login on %s (%s, %s ICT).
                Not you? %s%s
                """.formatted(notice.greeting(), email.device(), email.network(), at.format(CLOCK), noticeText,
                email.notMeUrl() == null ? "" : "\n" + email.notMeUrl());
        return new EmailMessage(email.to(), subject, text, render(notice));
    }

    private static String render(Notice notice) {
        Map<String, String> values = new LinkedHashMap<>();
        values.put("subject", escape(notice.subject()));
        values.put("preheader", escape(notice.intro()));
        values.put("logoUrl", escape(notice.logoUrl()));
        values.put("greeting", escape(notice.greeting()));
        values.put("intro", escape(notice.intro()));
        values.put("khmer", escape(notice.khmer()));
        values.put("label", escape(notice.label()));
        values.put("tag", escape(notice.tag()));
        values.put("title", escape(notice.title()));
        values.put("detail", escape(notice.detail()));
        values.put("button", notice.buttonUrl() == null ? ""
                : BUTTON.formatted(escape(notice.buttonUrl()), escape(notice.buttonText())));
        values.put("noticeTitle", escape(notice.noticeTitle()));
        values.put("noticeText", escape(notice.noticeText()));
        values.put("email", escape(notice.to()));
        String html = NOTICE;
        for (Map.Entry<String, String> value : values.entrySet()) {
            html = html.replace("${" + value.getKey() + "}", value.getValue());
        }
        return html;
    }

    private static String greeting(String name) {
        return name != null && !name.isBlank() ? "Hey " + name.strip() + "," : "Hey there,";
    }

    private static String size(long bytes) {
        if (bytes < 1024 * 1024) {
            return Math.max(1, bytes / 1024) + " KB";
        }
        return String.format(Locale.ENGLISH, "%.1f MB", bytes / (1024.0 * 1024.0));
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

    private record Notice(String subject, String greeting, String intro, String khmer, String label, String tag,
                          String title, String detail, String buttonUrl, String buttonText, String noticeTitle,
                          String noticeText, String to, String logoUrl) {
    }

    private record Copy(String subjectWord, String label, String greeting, String intro, String khmer,
                        String notYou) {
    }
}
