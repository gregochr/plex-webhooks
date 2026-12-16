package gregochr;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.scheduling.annotation.EnableScheduling;

/**
 * Entry point of CineLight, the service that reacts to Plex playback webhooks by driving the lights.
 * Scheduling is enabled for the periodic tasks configured in {@code SchedulingConfig}.
 */
@SpringBootApplication
@EnableScheduling
public class Main {
    /**
     * Starts the Spring application.
     *
     * @param args the command-line arguments, passed on to Spring Boot
     */
    public static void main(String[] args) {
        SpringApplication.run(Main.class, args);
    }
}
