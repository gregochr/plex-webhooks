package gregochr.controllers.hue;

import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

/** Public, read-only view of the scene catalog. It serves the cache and never calls hue-service. */
@RestController
@RequestMapping("/api/hue")
public class HueSceneCatalogController {
    private final HueSceneCatalog hueSceneCatalog;

    /**
     * Creates the controller.
     *
     * @param hueSceneCatalog the cached catalog to serve
     */
    public HueSceneCatalogController(HueSceneCatalog hueSceneCatalog) {
        this.hueSceneCatalog = hueSceneCatalog;
    }

    /**
     * The cached scenes with the configured start and stop scenes: {@code GET /api/hue/scenes}.
     *
     * @return the scene view
     */
    @GetMapping("/scenes")
    public HueSceneCatalog.View getScenes() {
        return hueSceneCatalog.view();
    }

    /** The rooms, zones and scenes hue-service reported, for the settings browser; 503 before the first read. */
    @GetMapping(value = "/resources", produces = "application/json")
    public ResponseEntity<Map<String, Object>> getResources() {
        return hueSceneCatalog.resources()
                .map(ResponseEntity::ok)
                .orElseGet(() -> ResponseEntity.status(503).body(Map.of("error", "hue-service unreachable")));
    }
}
