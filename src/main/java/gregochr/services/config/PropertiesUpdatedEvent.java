package gregochr.services.config;

import org.springframework.context.ApplicationEvent;

import java.util.Map;

/**
 * Application event published after configuration properties have been saved, so hot-reloadable components
 * such as {@code ScheduledTaskManager} can pick up their new values.
 */
public class PropertiesUpdatedEvent extends ApplicationEvent {
    private final Map<String, String> updatedProperties;

    /**
     * Creates the event.
     *
     * @param source the object that published the event
     * @param updatedProperties the changed property keys mapped to their new values
     */
    public PropertiesUpdatedEvent(Object source, Map<String, String> updatedProperties) {
        super(source);
        this.updatedProperties = updatedProperties;
    }

    public Map<String, String> getUpdatedProperties() {
        return updatedProperties;
    }
}
