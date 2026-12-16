package gregochr.clients.dto;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

/**
 * The times part of a sunrise-sunset.org response.
 *
 * @param sunrise the sunrise time as text, such as {@code 7:45:12 AM}
 * @param sunset the sunset time as text, in the same form
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public record SunriseSunsetResultDto(String sunrise, String sunset) {

    @Override
    public String toString() {
        return "[ Sunrise: %s, Sunset: %s ]".formatted(sunrise, sunset);
    }
}
