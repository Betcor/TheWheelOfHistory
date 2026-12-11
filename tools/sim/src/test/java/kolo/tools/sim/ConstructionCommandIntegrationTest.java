package kolo.tools.sim;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.ByteArrayOutputStream;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.util.List;
import kolo.content.loader.ContentLoader;
import kolo.engine.content.ContentPack;
import org.junit.jupiter.api.Test;

class ConstructionCommandIntegrationTest {

    @Test
    void simulationIsDeterministicWithoutViolationsAndBuilds() {
        ContentPack pack = ContentLoader.loadBundled();
        ConstructionOptions options =
                ConstructionOptions.parse(List.of("--seed", "42", "--years", "30", "--players", "1", "--npc", "few"));

        ConstructionSimulator.Result first = ConstructionSimulator.simulate(pack, options);
        ConstructionSimulator.Result second = ConstructionSimulator.simulate(pack, options);

        assertThat(second).isEqualTo(first);
        assertThat(first.violations()).isEmpty();
        assertThat(first.buildingsCompleted()).isGreaterThanOrEqualTo(1);
        assertThat(first.developCompleted()).isGreaterThanOrEqualTo(1);
    }

    @Test
    void commandPrintsSummaryAndExitsOk() {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        ByteArrayOutputStream err = new ByteArrayOutputStream();
        int code = SimMain.run(
                new String[] {"construction", "--seed", "42", "--years", "5", "--players", "1", "--npc", "few"},
                new PrintStream(out, true, StandardCharsets.UTF_8),
                new PrintStream(err, true, StandardCharsets.UTF_8));

        assertThat(code).isEqualTo(SimMain.OK);
        assertThat(out.toString(StandardCharsets.UTF_8)).contains("Симуляція будівництва", "Порушень інваріантів: 0");
        assertThat(err.toString(StandardCharsets.UTF_8)).isEmpty();
    }

    @Test
    void optionsHaveDefaultsAndRejectBadValues() {
        ConstructionOptions defaults = ConstructionOptions.parse(List.of());
        assertThat(defaults.years()).isEqualTo(ConstructionOptions.DEFAULT_YEARS);
        assertThat(defaults.seed()).isEqualTo(ConstructionOptions.DEFAULT_SEED);

        assertThatThrownBy(() -> ConstructionOptions.parse(List.of("--years", "0")))
                .isInstanceOf(UsageException.class);
        assertThatThrownBy(() -> ConstructionOptions.parse(List.of("--seed", "1", "--seed", "2")))
                .isInstanceOf(UsageException.class);
        assertThatThrownBy(() -> ConstructionOptions.parse(List.of("--bogus"))).isInstanceOf(UsageException.class);
    }
}
