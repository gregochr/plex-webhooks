package gregochr.architecture;

import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.classes;
import static com.tngtech.archunit.library.Architectures.layeredArchitecture;
import static com.tngtech.archunit.library.dependencies.SlicesRuleDefinition.slices;

import com.tngtech.archunit.lang.ArchRule;
import org.junit.jupiter.api.Test;

/**
 * The layers inside CineLight, and the rule that its packages form no cycle (home-control's ADR-0026).
 *
 * <p>From the top: the root package wires the application and nothing uses it. {@code controllers} are the HTTP face,
 * over {@code services.config.view} (the settings API), {@code services.events} (the playback history and the
 * handling of a Plex webhook) and {@code commands.execution} (running one Plex command). Below them are
 * {@code services.sse} and its {@code events.model}, {@code services.database} (the settings copy and the history
 * storage), {@code lights} (the room's lights for a playback), {@code commands} (the vocabulary of a Plex command) and
 * {@code services.config} (the settings), with the scheduler and the monotonic {@code Ticker} in {@code services}.
 * {@code homecontrol} (the client of hue-service), {@code clients} (the outside web APIs) and the Plex payload types
 * stand alone. A package that is not listed is in no layer, so the rule that lists every package fails until its
 * direction is decided here.
 */
class LayersArchitectureTest {

    private static final String BASE = Imports.BASE;

    @Test
    void theLayersAreRespected() {
        layeredArchitecture().consideringAllDependencies()
            .layer("Wiring").definedBy(BASE)
            .layer("Controllers").definedBy(BASE + ".controllers..")
            .layer("ConfigView").definedBy(BASE + ".services.config.view..")
            .layer("Events").definedBy(BASE + ".services.events")
            .layer("Sse").definedBy(BASE + ".services.sse..")
            .layer("EventModel").definedBy(BASE + ".services.events.model..")
            .layer("Execution").definedBy(BASE + ".commands.execution..")
            .layer("Database").definedBy(BASE + ".services.database..")
            .layer("Lights").definedBy(BASE + ".lights..")
            .layer("Commands").definedBy(BASE + ".commands")
            .layer("Scheduling").definedBy(BASE + ".services")
            .layer("Config").definedBy(BASE + ".services.config")
            .layer("PlexPayload").definedBy(BASE + ".services.plex..")
            .layer("HomeControl").definedBy(BASE + ".homecontrol..")
            .layer("Clients").definedBy(BASE + ".clients..")
            .whereLayer("Wiring").mayNotBeAccessedByAnyLayer()
            .whereLayer("Controllers").mayOnlyBeAccessedByLayers("Wiring")
            .whereLayer("ConfigView").mayOnlyBeAccessedByLayers("Controllers")
            .whereLayer("Events").mayOnlyBeAccessedByLayers("Controllers", "Wiring")
            .whereLayer("Sse").mayOnlyBeAccessedByLayers("Events", "Controllers")
            .whereLayer("EventModel").mayOnlyBeAccessedByLayers("Sse", "Events", "Controllers")
            .whereLayer("Execution").mayOnlyBeAccessedByLayers("Events", "Controllers")
            .whereLayer("Database").mayOnlyBeAccessedByLayers("Events", "Wiring")
            .whereLayer("Lights").mayOnlyBeAccessedByLayers("Execution", "ConfigView", "Events", "Controllers",
                "Wiring")
            .whereLayer("Commands").mayOnlyBeAccessedByLayers("Lights", "Execution", "ConfigView", "EventModel",
                "Events", "Controllers", "Wiring")
            .whereLayer("Scheduling").mayOnlyBeAccessedByLayers("Database", "Sse", "Events", "Controllers", "Wiring")
            .whereLayer("Config").mayOnlyBeAccessedByLayers("Scheduling", "Commands", "Lights", "Database",
                "Execution", "ConfigView", "Sse", "Events", "Controllers", "Wiring")
            .whereLayer("PlexPayload").mayOnlyBeAccessedByLayers("Execution", "Events", "Controllers")
            .whereLayer("HomeControl").mayOnlyBeAccessedByLayers("Lights", "Controllers", "Wiring")
            .whereLayer("Clients").mayOnlyBeAccessedByLayers("Wiring")
            .because("each layer uses only the ones below it, so the settings, the vocabulary of a Plex command, the "
                + "lights, the stored history and the HTTP face never depend on each other in a circle")
            .check(Imports.main());
    }

    @Test
    void everyClassIsInALayer() {
        ArchRule rule = classes()
                .should().resideInAnyPackage(BASE, BASE + ".controllers..", BASE + ".lights..", BASE + ".services",
                BASE + ".services.config..", BASE + ".services.database..", BASE + ".services.events..",
                BASE + ".services.plex..", BASE + ".services.sse..", BASE + ".commands..", BASE + ".homecontrol..",
                BASE + ".clients..")
                .because("a new package must be added to the layers above, with the direction its dependencies "
                        + "may take");
        rule.check(Imports.main());
    }

    @Test
    void thePackagesHaveNoCycles() {
        slices().assignedFrom(PackageSlices.of(BASE)).should().beFreeOfCycles().check(Imports.main());
    }
}
