package gregochr.services.sse;

import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import java.time.Instant;

public record SseClient(
        String clientId,
        SseEmitter emitter,
        String userAgent,
        String ipAddress,
        Instant connectedAt
) {
    public String getBrowserInfo() {
        if (userAgent == null || userAgent.isEmpty()) {
            return "Unknown";
        }

        return "%s on %s".formatted(browser(userAgent), os(userAgent));
    }

    private static String browser(String userAgent) {
        if (userAgent.contains("Edg/")) {
            return "Edge";
        }
        if (userAgent.contains("Chrome/")) {
            return "Chrome";
        }
        if (userAgent.contains("Safari/") && !userAgent.contains("Chrome")) {
            return "Safari";
        }
        if (userAgent.contains("Firefox/")) {
            return "Firefox";
        }
        return "Unknown";
    }

    private static String os(String userAgent) {
        if (userAgent.contains("Windows")) {
            return "Windows";
        }
        if (userAgent.contains("iPhone") || userAgent.contains("iPad")) {
            return "iOS";
        }
        if (userAgent.contains("Mac OS X")) {
            return "macOS";
        }
        if (userAgent.contains("Android")) {
            return "Android";
        }
        if (userAgent.contains("Linux")) {
            return "Linux";
        }
        return "Unknown";
    }
}
