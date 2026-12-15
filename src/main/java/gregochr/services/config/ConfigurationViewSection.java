package gregochr.services.config;

import java.util.List;

/**
 * A titled group of {@link ConfigurationViewItem}s on the configuration page.
 *
 * @param title the section heading
 * @param items the visible properties in the section
 * @param editable true when every item is a boolean or number, so the section can be edited in the page
 */
public record ConfigurationViewSection(
        String title,
        List<ConfigurationViewItem> items,
        boolean editable
) {
}
