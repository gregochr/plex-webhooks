package gregochr.services.config;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.Answers;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.web.DefaultSecurityFilterChain;
import org.springframework.security.web.SecurityFilterChain;

import static org.junit.jupiter.api.Assertions.assertSame;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

@DisplayName("Security Config filter chain bean")
public class SecurityConfigChainTest {

    @DisplayName("securityFilterChain returns the chain the builder produced, never null")
    @Test
    public void returnsTheBuiltChain() throws Exception {
        HttpSecurity http = mock(HttpSecurity.class, Answers.RETURNS_SELF);
        DefaultSecurityFilterChain built = mock(DefaultSecurityFilterChain.class);
        when(http.build()).thenReturn(built);

        SecurityFilterChain chain = new SecurityConfig("admin", "cinelight").securityFilterChain(http);

        assertSame(built, chain);
    }
}
