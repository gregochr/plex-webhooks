package gregochr.clients.dto;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;
import tools.jackson.core.JsonParser;
import tools.jackson.core.JsonToken;
import tools.jackson.databind.DeserializationContext;
import tools.jackson.databind.ValueDeserializer;
import tools.jackson.databind.annotation.JsonDeserialize;

/**
 * The sunrise-sunset.org response.
 *
 * @param status the provider's status, such as {@code OK}
 * @param tzid the time zone id the provider used
 * @param sunriseSunsetResultDto the {@code results} object, null when the provider answered with an error
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public record SunriseSunsetResponseDto(
        String status,
        String tzid,
        @JsonProperty("results")
        @JsonDeserialize(using = SunriseSunsetResponseDto.ResultsDeserializer.class)
        SunriseSunsetResultDto sunriseSunsetResultDto) {

    @Override
    public String toString() {
        return "[ Status: %s, tzid: %s, %s ]".formatted(status, tzid, sunriseSunsetResultDto);
    }

    /**
     * sunrise-sunset.org answers an error with {@code "results": ""} instead of an object. That reads as a null
     * result, so the response still carries the provider's status.
     */
    static class ResultsDeserializer extends ValueDeserializer<SunriseSunsetResultDto> {

        @Override
        public SunriseSunsetResultDto deserialize(JsonParser parser, DeserializationContext context) {
            if (parser.currentToken() == JsonToken.VALUE_STRING && parser.getString().isBlank()) {
                return null;
            }
            // Anything else is read as usual, so a non-empty string is still rejected by Jackson.
            return context.readValue(parser, SunriseSunsetResultDto.class);
        }
    }
}
