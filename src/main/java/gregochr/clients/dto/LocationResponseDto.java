package gregochr.clients.dto;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;

/**
 * The postcodes.io lookup response.
 *
 * @param status the HTTP-style status code the provider reports
 * @param locationResultDto the {@code result} object holding the coordinates
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public record LocationResponseDto(int status, @JsonProperty("result") LocationResultDto locationResultDto) {

    @Override
    public String toString() {
        return "[ Status: %d, %s ]".formatted(status, locationResultDto);
    }
}
