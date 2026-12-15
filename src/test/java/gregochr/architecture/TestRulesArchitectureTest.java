package gregochr.architecture;

import org.junit.jupiter.api.Test;

/** Rules for the tests themselves, which AGENTS.md asks reviewers to look for. */
class TestRulesArchitectureTest {

    @Test
    void theTestRulesHold() {
        TestRules.all().check(Imports.tests());
    }
}
