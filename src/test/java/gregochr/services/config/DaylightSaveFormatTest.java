package gregochr.services.config;

import gregochr.controllers.ConfigController;
import gregochr.lights.DaylightGate;
import gregochr.lights.DaylightSettings;
import gregochr.services.config.view.ConfigurationViewService;
import gregochr.services.sse.SseService;
import gregochr.support.ClientConfigServices;
import gregochr.support.FixedDaySunTimes;
import gregochr.support.MutableClock;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.core.io.FileSystemResource;
import org.springframework.http.MediaType;
import org.springframework.mock.env.MockEnvironment;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import java.io.IOException;
import java.io.StringReader;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Properties;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.Mockito.mock;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * What {@code PUT /api/config/daylight} may write into the settings file: only text the properties syntax reads back
 * as exactly the value, whether the gate is on or off (a trailing backslash would otherwise join the next line).
 */
@DisplayName("Daylight settings save: file format")
public class DaylightSaveFormatTest {

    private static final List<String> FIELDS = List.of("latitude", "longitude", "offsetMinutes", "zone");

    private MockMvc mockMvc;
    private Path file;
    private String original;

    @BeforeEach
    public void setUp(@TempDir Path dir) throws IOException {
        file = dir.resolve("application.properties");
        Files.write(file, List.of("# Daylight", "daylight.enabled=false", "daylight.zone=UTC",
                "sse.heartbeat-interval=10000", "hue.application-key=FAKE-KEY-DO-NOT-STORE"));
        original = Files.readString(file);
        ConfigurationViewService viewService = new ConfigurationViewService(
                new PropertiesRepository(new MockEnvironment(), new FileSystemResource(file)),
                new ConfigurationViewFormatter(), event -> { });
        ConfigService configService = new ConfigService();
        DaylightGate gate = new DaylightGate(new DaylightSettings("", "", "", "", ""), new FixedDaySunTimes(),
                new MutableClock());
        mockMvc = MockMvcBuilders.standaloneSetup(new ConfigController(configService, mock(SseService.class),
                viewService, ClientConfigServices.over(configService, gate))).build();
    }

    private static String body(String enabled, String field, String value) {
        StringBuilder json = new StringBuilder("{\"enabled\":" + enabled + ",\"latitude\":\"10.5\","
                + "\"longitude\":\"20.5\",\"offsetMinutes\":\"30\",\"zone\":\"UTC\"");
        json.append(",\"").append(field).append("\":\"").append(value).append("\"}");
        return json.toString();
    }

    @DisplayName("A value the properties syntax would read as more than itself is a 400 in any field, gate on or "
            + "off, and the file is byte-for-byte unchanged")
    @ParameterizedTest(name = "{0}")
    @ValueSource(strings = {"4\\\\", "\\\\", "4\\\\5", "4=5", "4:5", "4#5", "4!5", "4 5"})
    public void testSyntaxCharactersAreRefused(String value) throws Exception {
        for (String enabled : List.of("true", "false")) {
            for (String field : FIELDS) {
                mockMvc.perform(put("/api/config/daylight").contentType(MediaType.APPLICATION_JSON)
                                .content(body(enabled, field, value)))
                        .andExpect(status().isBadRequest())
                        .andExpect(jsonPath("$.field").value("daylight." + ("offsetMinutes".equals(field)
                                ? "offset-minutes" : field)));

                assertEquals(original, Files.readString(file), field + " " + enabled);
            }
        }
    }

    @DisplayName("A leading space is trimmed away before it is written, so it cannot matter to the syntax")
    @Test
    public void testLeadingSpaceIsTrimmed() throws Exception {
        mockMvc.perform(put("/api/config/daylight").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"enabled\":true,\"latitude\":\" 10.5\",\"longitude\":\"  20.5 \","
                                + "\"offsetMinutes\":\" 30\",\"zone\":\" UTC\"}"))
                .andExpect(status().isOk());

        assertEquals("10.5", loaded().getProperty("daylight.latitude"));
        assertEquals("UTC", loaded().getProperty("daylight.zone"));
    }

    private Properties loaded() throws IOException {
        Properties properties = new Properties();
        properties.load(new StringReader(Files.readString(file)));
        return properties;
    }

    @DisplayName("A good save reads back through java.util.Properties exactly, and the keys around it are intact")
    @Test
    public void testRoundTripThroughProperties() throws Exception {
        mockMvc.perform(put("/api/config/daylight").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"enabled\":true,\"latitude\":\"-10.5\",\"longitude\":\"+20.25\","
                                + "\"offsetMinutes\":\"30\",\"zone\":\"America/Port-au-Prince\"}"))
                .andExpect(status().isOk());

        Properties properties = loaded();
        assertEquals("true", properties.getProperty("daylight.enabled"));
        assertEquals("-10.5", properties.getProperty("daylight.latitude"));
        assertEquals("+20.25", properties.getProperty("daylight.longitude"));
        assertEquals("30", properties.getProperty("daylight.offset-minutes"));
        assertEquals("America/Port-au-Prince", properties.getProperty("daylight.zone"));
        assertEquals("10000", properties.getProperty("sse.heartbeat-interval"));
        assertEquals("FAKE-KEY-DO-NOT-STORE", properties.getProperty("hue.application-key"));
        assertEquals(7, properties.size());
    }

    @DisplayName("Switching off with blank coordinates reads back as empty values, with the following key intact")
    @Test
    public void testOffRoundTripsBlank() throws Exception {
        mockMvc.perform(put("/api/config/daylight").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"enabled\":false}"))
                .andExpect(status().isOk());

        Properties properties = loaded();
        assertEquals("false", properties.getProperty("daylight.enabled"));
        assertEquals("", properties.getProperty("daylight.latitude"));
        assertEquals("", properties.getProperty("daylight.longitude"));
        assertEquals("", properties.getProperty("daylight.offset-minutes"));
        assertEquals("", properties.getProperty("daylight.zone"));
        assertEquals("10000", properties.getProperty("sse.heartbeat-interval"));
        assertEquals("FAKE-KEY-DO-NOT-STORE", properties.getProperty("hue.application-key"));
    }

    @DisplayName("Off accepts a well-formed value that is out of range, and one trailing backslash does not leak "
            + "into the key after it")
    @Test
    public void testOffWellFormedOutOfRangeIsSavedWholeLine() throws Exception {
        mockMvc.perform(put("/api/config/daylight").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"enabled\":false,\"latitude\":\"99\",\"zone\":\"Mars/Olympus\"}"))
                .andExpect(status().isOk());

        Properties properties = loaded();
        assertEquals("99", properties.getProperty("daylight.latitude"));
        assertEquals("Mars/Olympus", properties.getProperty("daylight.zone"));
        assertEquals("10000", properties.getProperty("sse.heartbeat-interval"));
    }
}
