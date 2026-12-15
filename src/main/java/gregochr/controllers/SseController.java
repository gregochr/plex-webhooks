package gregochr.controllers;

import gregochr.services.sse.SseService;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

/** Serves the server-sent event stream that dashboards subscribe to. */
@RestController
@RequestMapping("/api")
public class SseController {
    private final SseService sseService;

    /**
     * Creates the controller.
     *
     * @param sseService registers subscribers and broadcasts to them
     */
    public SseController(SseService sseService) {
        this.sseService = sseService;
    }

    /**
     * Opens an event stream: {@code GET /api/events?clientId=...}. The client address is the first entry of
     * {@code X-Forwarded-For} when present, otherwise the socket's remote address.
     *
     * @param clientId the caller's own identifier for this subscription
     * @param userAgent the {@code User-Agent} header, empty when absent
     * @param request the request, used to find the client address
     * @return the emitter the events are written to
     */
    @GetMapping(path = "/events", produces = MediaType.TEXT_EVENT_STREAM_VALUE)
    public SseEmitter subscribe(
            @RequestParam String clientId,
            @RequestHeader(value = "User-Agent", defaultValue = "") String userAgent,
            HttpServletRequest request) {
        String ipAddress = getClientIpAddress(request);
        return sseService.subscribe(clientId, userAgent, ipAddress);
    }

    private String getClientIpAddress(HttpServletRequest request) {
        // Check for forwarded IP (if behind proxy/load balancer)
        String xForwardedFor = request.getHeader("X-Forwarded-For");
        if (xForwardedFor != null && !xForwardedFor.isEmpty()) {
            return xForwardedFor.split(",")[0].trim();
        }
        return request.getRemoteAddr();
    }
}
