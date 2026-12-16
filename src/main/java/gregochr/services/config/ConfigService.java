package gregochr.services.config;

import org.springframework.stereotype.Component;

/**
 * Holds runtime configuration flags that can be switched without a restart. At present this is only whether the
 * Hue integration is enabled; the flag starts enabled and is safe to read and write from any thread.
 */
@Component
public class ConfigService {
    private volatile boolean hueIntegrationEnabled = true;

    public boolean isHueIntegrationEnabled() {
        return hueIntegrationEnabled;
    }

    public void setHueIntegrationEnabled(boolean enabled) {
        this.hueIntegrationEnabled = enabled;
    }
}
