package gregochr.services.config;

import edu.umd.cs.findbugs.annotations.SuppressFBWarnings;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.security.config.Customizer;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.core.userdetails.User;
import org.springframework.security.core.userdetails.UserDetailsService;
import org.springframework.security.provisioning.InMemoryUserDetailsManager;
import org.springframework.security.web.SecurityFilterChain;

/**
 * Spring Security setup for the app: stateless HTTP Basic authentication in front of the configuration and
 * debug write endpoints, with the dashboard, events stream, Plex webhook and health check left open.
 */
@Configuration
@EnableWebSecurity
public class SecurityConfig {

    private final String adminUsername;
    private final String adminPassword;

    /**
     * Creates the configuration with the single admin account's credentials.
     *
     * @param adminUsername the admin user name, from {@code app.admin.username}
     * @param adminPassword the admin password, from {@code app.admin.password}
     */
    public SecurityConfig(@Value("${app.admin.username}") String adminUsername,
            @Value("${app.admin.password}") String adminPassword) {
        this.adminUsername = adminUsername;
        this.adminPassword = adminPassword;
    }

    /**
     * Defines the security filter chain. CSRF and sessions are off (stateless Basic auth). Public: the dashboard
     * assets, the read-only {@code /api} routes, {@code POST /plex} and {@code /actuator/health}. Other actuator
     * paths are denied. {@code PUT /api/config/**} and {@code POST /api/debug/**} need authentication.
     *
     * @param http the builder Spring Security supplies
     * @return the filter chain
     * @throws Exception if the chain cannot be built
     */
    @SuppressFBWarnings(
            value = "SPRING_CSRF_PROTECTION_DISABLED",
            justification = "CineLight is a stateless, single-user home-network appliance using HTTP Basic auth. "
                    + "There are no browser session cookies, so CSRF is not a threat vector here."
    )
    @Bean
    public SecurityFilterChain securityFilterChain(HttpSecurity http) throws Exception {
        http
            .csrf(csrf -> csrf.disable())
            .sessionManagement(session -> session.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
            .authorizeHttpRequests(auth -> auth
                .requestMatchers(HttpMethod.GET, "/", "/index.html", "/assets/**",
                        "/api/events", "/api/hue/**", "/api/dirigera/**",
                        "/api/config", "/api/config/sections").permitAll()
                .requestMatchers(HttpMethod.POST, "/plex").permitAll()
                .requestMatchers("/favicon.svg", "/philips-hue-logo.png", "/hue-logo.png").permitAll()
                // Health only: Docker's HEALTHCHECK and prod-health.sh call it without credentials. Everything
                // else under /actuator is denied outright, so an endpoint exposed later is not public by accident.
                .requestMatchers("/actuator/health/**").permitAll()
                .requestMatchers("/actuator/**").denyAll()
                .requestMatchers(HttpMethod.PUT, "/api/config/**").authenticated()
                .requestMatchers(HttpMethod.POST, "/api/debug/**").authenticated()
                .anyRequest().permitAll()
            )
                .httpBasic(Customizer.withDefaults());

        return http.build();
    }

    /**
     * Defines the in-memory user store holding the one admin user, with the {@code ADMIN} role, built from the
     * configured credentials.
     *
     * @return the user details service used by HTTP Basic authentication
     */
    @Bean
    public UserDetailsService userDetailsService() {
        return new InMemoryUserDetailsManager(
            User.withUsername(adminUsername)
                .password("{noop}" + adminPassword)
                .roles("ADMIN")
                .build()
        );
    }
}
