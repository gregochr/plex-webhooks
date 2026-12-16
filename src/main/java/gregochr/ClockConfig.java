package gregochr;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.time.Clock;

/**
 * Supplies the application's single {@link Clock}. Code that needs the current time takes this bean so tests can
 * replace it with a fixed clock.
 */
@Configuration
public class ClockConfig {

    /** Creates the {@link Clock} bean from the system default time zone. */
    @Bean
    public Clock clock() {
        return Clock.systemDefaultZone();
    }
}
