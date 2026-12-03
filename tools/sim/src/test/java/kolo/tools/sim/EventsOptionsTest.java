package kolo.tools.sim;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.nio.file.Path;
import java.util.List;
import kolo.engine.state.NpcShare;
import kolo.engine.state.PowerCorridor;
import org.junit.jupiter.api.Test;

class EventsOptionsTest {

    @Test
    void parsesCheckModeWithOptionalContent() {
        EventsOptions defaults = EventsOptions.parse(List.of("--check"));
        assertThat(defaults.mode()).isEqualTo(EventsOptions.Mode.CHECK);
        assertThat(defaults.content()).isEmpty();

        EventsOptions custom = EventsOptions.parse(List.of("--check", "--content", "/tmp/events"));
        assertThat(custom.mode()).isEqualTo(EventsOptions.Mode.CHECK);
        assertThat(custom.content()).contains(Path.of("/tmp/events"));
    }

    @Test
    void parsesSimulateModeWithDefaultsAndOverrides() {
        EventsOptions defaults = EventsOptions.parse(List.of("--simulate", "200"));
        assertThat(defaults.mode()).isEqualTo(EventsOptions.Mode.SIMULATE);
        assertThat(defaults.years()).isEqualTo(200);
        assertThat(defaults.runs()).isEqualTo(EventsOptions.DEFAULT_RUNS);
        assertThat(defaults.seed()).isEqualTo(EventsOptions.DEFAULT_SEED);
        assertThat(defaults.players()).isEqualTo(EventsOptions.DEFAULT_PLAYERS);
        assertThat(defaults.npcShare()).isEqualTo(EventsOptions.DEFAULT_NPC_SHARE);
        assertThat(defaults.corridor()).isEqualTo(PowerCorridor.DEFAULT);
        assertThat(defaults.content()).isEmpty();

        EventsOptions custom = EventsOptions.parse(List.of(
                "--simulate",
                "50",
                "--runs",
                "10",
                "--seed",
                "77",
                "--players",
                "4",
                "--npc",
                "few",
                "--corridor",
                "full_chaos",
                "--content",
                "/tmp/c"));
        assertThat(custom.years()).isEqualTo(50);
        assertThat(custom.runs()).isEqualTo(10);
        assertThat(custom.seed()).isEqualTo(77L);
        assertThat(custom.players()).isEqualTo(4);
        assertThat(custom.npcShare()).isEqualTo(NpcShare.FEW);
        assertThat(custom.corridor()).isEqualTo(PowerCorridor.FULL_CHAOS);
        assertThat(custom.content()).contains(Path.of("/tmp/c"));
    }

    @Test
    void rejectsMissingConflictingOrInvalidOptions() {
        assertUsage(List.of(), "error.usage.events_missing_mode");
        assertUsage(List.of("--check", "--simulate", "10"), "error.usage.events_conflicting_modes");
        assertUsage(List.of("--check", "--runs", "5"), "error.usage.option_only_for_simulate");
        assertUsage(List.of("--check", "--seed", "1"), "error.usage.option_only_for_simulate");
        assertUsage(List.of("--check", "--players", "2"), "error.usage.option_only_for_simulate");
        assertUsage(List.of("--check", "--npc", "few"), "error.usage.option_only_for_simulate");
        assertUsage(List.of("--check", "--corridor", "classic"), "error.usage.option_only_for_simulate");
        assertUsage(List.of("--simulate", "0"), "error.usage.out_of_range");
        assertUsage(List.of("--simulate", "10", "--runs", "0"), "error.usage.out_of_range");
        assertUsage(List.of("--simulate", "abc"), "error.usage.not_a_number");
        assertUsage(List.of("--check", "--check"), "error.usage.duplicate_option");
        assertUsage(List.of("--unknown"), "error.usage.unknown_option");
    }

    private static void assertUsage(List<String> args, String expectedKey) {
        assertThatThrownBy(() -> EventsOptions.parse(args))
                .isInstanceOfSatisfying(
                        UsageException.class, e -> assertThat(e.key()).isEqualTo(expectedKey));
    }
}
