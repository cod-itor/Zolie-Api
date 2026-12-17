package com.example.zolieapi.common;

import java.util.Locale;
import lombok.experimental.UtilityClass;

@UtilityClass
public class Devices {

    public static final String ANDROID = "android";
    public static final String IOS = "ios";
    public static final String WEB = "web";
    public static final String UNKNOWN = "unknown";

    public String platform(String userAgent) {
        String agent = lower(userAgent);
        if (agent.contains("android") || agent.contains("okhttp")) {
            return ANDROID;
        }
        if (agent.contains("iphone") || agent.contains("ipad") || agent.contains("cfnetwork")) {
            return IOS;
        }
        if (agent.contains("mozilla")) {
            return WEB;
        }
        return UNKNOWN;
    }

    public String label(String userAgent) {
        String agent = lower(userAgent);
        if (agent.contains("okhttp")) {
            return "Android phone";
        }
        if (agent.contains("cfnetwork")) {
            return "iPhone";
        }
        String browser = browser(agent);
        String system = system(agent);
        if (browser != null && system != null) {
            return browser + " on " + system;
        }
        if (system != null) {
            return system;
        }
        return browser != null ? browser : "Unknown device";
    }

    public String network(String ip) {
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

    private String browser(String agent) {
        if (agent.contains("edg/")) {
            return "Edge";
        }
        if (agent.contains("opr/") || agent.contains("opera")) {
            return "Opera";
        }
        if (agent.contains("samsungbrowser")) {
            return "Samsung Internet";
        }
        if (agent.contains("firefox/") || agent.contains("fxios")) {
            return "Firefox";
        }
        if (agent.contains("chrome/") || agent.contains("crios")) {
            return "Chrome";
        }
        if (agent.contains("safari/")) {
            return "Safari";
        }
        return null;
    }

    private String system(String agent) {
        if (agent.contains("android")) {
            return "Android";
        }
        if (agent.contains("iphone")) {
            return "iPhone";
        }
        if (agent.contains("ipad")) {
            return "iPad";
        }
        if (agent.contains("windows")) {
            return "Windows";
        }
        if (agent.contains("cros")) {
            return "ChromeOS";
        }
        if (agent.contains("mac os") || agent.contains("macintosh")) {
            return "Mac";
        }
        if (agent.contains("linux")) {
            return "Linux";
        }
        return null;
    }

    private String lower(String value) {
        return value == null ? "" : value.toLowerCase(Locale.ROOT);
    }
}
