package gregochr.clients;

import gregochr.clients.dto.SunriseSunsetResponseDto;
import jakarta.annotation.Nullable;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;

import java.time.Clock;
import java.time.LocalTime;

/** Calls the sunrise-sunset.org API for sunrise and sunset times at a location. */
@Component
public class SunriseSunsetClient {
    private static final Logger LOGGER = LogManager.getLogger(SunriseSunsetClient.class);
    private static final String SUNRISE_SUNSET_SERVICE_URL = "https://api.sunrise-sunset.org/json?lat={lat}&lng={lng}&date={date}";

    private final RestClient restClient;
    private final Clock clock;

    /**
     * Creates the client with the HTTP client to call through and the clock used to judge the current time.
     *
     * @param restClient the shared REST client
     * @param clock the application clock
     */
    public SunriseSunsetClient(RestClient restClient, Clock clock) {
        this.restClient = restClient;
        this.clock = clock;
    }

    /**
     * Fetches today's sunrise and sunset times for a location.
     *
     * @param latitude the latitude in degrees
     * @param longitude the longitude in degrees
     * @return the provider's response, or null if it sent no body
     */
    public SunriseSunsetResponseDto getSunsetTimeForToday(double latitude, double longitude) {
        return getSunriseSunsetResponseDto(latitude, longitude, "today");
    }

    /**
     * Fetches the sunrise and sunset times for a given date at a location.
     *
     * @param latitude the latitude in degrees
     * @param longitude the longitude in degrees
     * @param date the date in a form the provider accepts, such as {@code 2026-12-15}
     * @return the provider's response, or null if it sent no body
     */
    public SunriseSunsetResponseDto getSunsetTimeForDate(double latitude, double longitude, String date) {
        return getSunriseSunsetResponseDto(latitude, longitude, date);
    }

    /**
     * Says whether the current time of day, by the injected clock, is later than the given sunset time.
     *
     * @param sunsetTime the sunset time to compare with
     * @return true if it is now after {@code sunsetTime}
     */
    public boolean isAfterSunset(LocalTime sunsetTime) {
        return LocalTime.now(clock).isAfter(sunsetTime);
    }

    @Nullable
    private SunriseSunsetResponseDto getSunriseSunsetResponseDto(double latitude, double longitude, String date) {
        SunriseSunsetResponseDto sunriseSunsetResponse = restClient
                .get()
                .uri(SUNRISE_SUNSET_SERVICE_URL, latitude, longitude, date)
                .retrieve()
                .body(SunriseSunsetResponseDto.class);

        LOGGER.info("[ Sunrise / sunset: {} ]", sunriseSunsetResponse);
        if (sunriseSunsetResponse != null && sunriseSunsetResponse.sunriseSunsetResultDto() == null) {
            LOGGER.warn("[ Sunrise / sunset lookup returned status {} with no results ]",
                    sunriseSunsetResponse.status());
        }
        return sunriseSunsetResponse;
    }
}
