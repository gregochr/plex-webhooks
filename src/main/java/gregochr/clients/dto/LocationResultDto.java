package gregochr.clients.dto;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

/**
 * The coordinates part of a postcodes.io response.
 *
 * @param longitude the longitude in degrees
 * @param latitude the latitude in degrees
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public record LocationResultDto(double longitude, double latitude) {

    @Override
    public String toString() {
        return "[ Latitude: %s, Longitude: %s ]".formatted(latitude, longitude);
    }
}
