package gregochr.services.config;

import org.springframework.core.env.Environment;
import org.springframework.core.io.Resource;

/**
 * Builds a {@link PropertiesRepository} over a given settings resource, for tests outside this package that need to
 * supply a file (or an unreadable resource); the constructor that takes one is package-private on purpose.
 */
public final class PropertiesRepositories {

    private PropertiesRepositories() {
    }

    /**
     * A repository reading and writing the given resource.
     *
     * @param environment the environment the repository reads its values from
     * @param resource the settings resource
     * @return the repository
     */
    public static PropertiesRepository over(Environment environment, Resource resource) {
        return new PropertiesRepository(environment, resource);
    }
}
