package gregochr.clients;

import gregochr.clients.dto.LocationResponseDto;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;
import org.springframework.web.client.RestClient;

/** Looks up the latitude and longitude of the configured postcode through the postcodes.io API. */
@Component
public class LocationClient {
    private static final Logger LOGGER = LogManager.getLogger(LocationClient.class);
    private static final String POSTCODE_SERVICE_URL = "https://api.postcodes.io/postcodes/{postCode}";

    private final RestClient restClient;
    private volatile String postCode;

    /**
     * Creates the client with the HTTP client to call through and the starting postcode.
     *
     * @param restClient the shared REST client
     * @param postCode the initial postcode, from the {@code postcode} property
     */
    public LocationClient(RestClient restClient, @Value("${postcode}") String postCode) {
        this.restClient = restClient;
        this.postCode = postCode;
    }

    public void setPostCode(String postCode) {
        this.postCode = postCode;
    }

    public String getPostCode() {
        return this.postCode;
    }

    /**
     * Asks postcodes.io for the coordinates of the current postcode, with spaces removed as the API expects.
     *
     * @return the provider's response, or null if it sent no body
     */
    public LocationResponseDto getLatitudeAndLogitude() {
        LOGGER.info("[ Postcode : {} ]", this.postCode);

        LocationResponseDto locationResponse = restClient
                .get()
                .uri(POSTCODE_SERVICE_URL, getPostCodeFormattedForPostCodesAPI())
                .retrieve()
                .body(LocationResponseDto.class);

        LOGGER.info("[ Location: {} ]", locationResponse);

        return locationResponse;
    }

    private String getPostCodeFormattedForPostCodesAPI() {
        return StringUtils.delete(this.postCode, " ");
    }
}
