package gregochr.services.sse;

import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import java.time.Instant;

/**
 * One connected server-sent-events subscriber.
 *
 * @param clientId the id the browser supplied, used to replace an earlier connection from the same client
 * @param emitter the open response stream events are written to
 * @param userAgent the {@code User-Agent} header, possibly null
 * @param ipAddress the remote address of the connection
 * @param connectedAt when the subscription was made
 */
public record SseClient(
        String clientId,
        SseEmitter emitter,
        String userAgent,
        String ipAddress,
        Instant connectedAt
) {
    /**
     * A short description of the client's browser and operating system taken from its User-Agent, such as
     * {@code Chrome on macOS}.
     *
     * @return that description, or {@code Unknown} if there is no User-Agent
     */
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
