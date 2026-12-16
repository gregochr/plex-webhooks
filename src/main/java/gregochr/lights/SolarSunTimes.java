package gregochr.lights;

import com.gregochr.solarutils.SolarCalculator;
import org.springframework.stereotype.Component;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;

/**
 * {@link SunTimes} from solar-utils, which calculates offline. Where the sun neither rises nor sets (polar day or
 * night) it returns the same midnight for both, which {@link DaylightGate} reads as "cannot tell".
 */
@Component
public class SolarSunTimes implements SunTimes {
    private final SolarCalculator calculator = new SolarCalculator();

    @Override
    public LocalDateTime sunrise(double latitude, double longitude, LocalDate date, ZoneId zone) {
        return calculator.sunrise(latitude, longitude, date, zone);
    }

    @Override
    public LocalDateTime sunset(double latitude, double longitude, LocalDate date, ZoneId zone) {
        return calculator.sunset(latitude, longitude, date, zone);
    }
}
