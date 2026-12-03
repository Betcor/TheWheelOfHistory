package kolo.tools.sim;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.TreeMap;
import java.util.TreeSet;
import kolo.engine.content.ContentPack;
import kolo.engine.content.event.EventDef;
import kolo.engine.content.event.EventId;
import kolo.engine.content.event.EventScope;
import kolo.engine.content.event.EventTrigger;
import kolo.engine.generation.map.WorldSizeInput;
import kolo.engine.generation.world.StartWorld;
import kolo.engine.generation.world.WorldGenerator;
import kolo.engine.generation.world.WorldStates;
import kolo.engine.rng.Rng;
import kolo.engine.state.WorldState;
import kolo.engine.turn.GameEvent;
import kolo.engine.turn.TurnPipeline;
import kolo.engine.turn.TurnResult;

/**
 * Симулятор частоти подій ({@code events --simulate <років> --runs <N>}, ADR 0018, {@code docs/EVENTS.md §11}).
 *
 * <p>Проганяє {@code runs} незалежних світів із послідовними seed-ами {@code seed .. seed + runs - 1} на задану
 * кількість років через реальний {@link TurnPipeline} і підсумовує спрацювання кожної активної події.
 */
final class EventSimulator {

    record EventStats(EventId id, EventScope scope, EventTrigger trigger, long totalFired, int runsWithEvent) {
        EventStats {
            Objects.requireNonNull(id, "id");
            Objects.requireNonNull(scope, "scope");
            Objects.requireNonNull(trigger, "trigger");
        }
    }

    record Result(
            String contentHash,
            EventsOptions options,
            int totalCountries,
            long totalFired,
            long totalChoicesResolved,
            long totalEffectsSkipped,
            List<EventStats> events) {

        Result {
            Objects.requireNonNull(contentHash, "contentHash");
            Objects.requireNonNull(options, "options");
            events = List.copyOf(Objects.requireNonNull(events, "events"));
        }

        List<EventId> neverFired() {
            return events.stream()
                    .filter(s -> s.totalFired() == 0)
                    .map(EventStats::id)
                    .toList();
        }

        List<String> render() {
            List<String> lines = new ArrayList<>();
            long lastSeed = options.seed() + options.runs() - 1;
            lines.add(SimText.text(
                    "events.sim.header",
                    options.years(),
                    options.runs(),
                    options.seed(),
                    lastSeed,
                    options.players(),
                    options.npcShare().key(),
                    SimText.text("corridor." + options.corridor().key()),
                    contentHash));
            lines.add(SimText.text(
                    "events.sim.totals", totalCountries, totalFired, totalChoicesResolved, totalEffectsSkipped));

            if (events.isEmpty()) {
                lines.add(SimText.text("events.sim.no_events"));
                return lines;
            }

            lines.add(SimText.text("events.sim.table_header"));
            long countryYears = (long) totalCountries * options.years();
            long worldYears = (long) options.runs() * options.years();
            for (EventStats stat : events) {
                double avgPerRun = (double) stat.totalFired() / options.runs();
                double runPct = 100.0 * stat.runsWithEvent() / options.runs();
                String rateText;
                if (stat.scope() == EventScope.COUNTRY && countryYears > 0) {
                    double per100 = 100.0 * stat.totalFired() / countryYears;
                    rateText = SimText.text("events.sim.rate_country", format2(per100));
                } else {
                    double per100 = worldYears > 0 ? 100.0 * stat.totalFired() / worldYears : 0.0;
                    rateText = SimText.text("events.sim.rate_world", format2(per100));
                }
                lines.add(SimText.text(
                        "events.sim.row",
                        stat.id().value(),
                        formatTrigger(stat.trigger()),
                        stat.totalFired(),
                        format2(avgPerRun),
                        format1(runPct),
                        rateText));
            }

            List<EventId> zero = neverFired();
            if (!zero.isEmpty()) {
                String joined =
                        String.join(", ", zero.stream().map(EventId::value).toList());
                lines.add(SimText.text("events.sim.never_fired", zero.size(), joined));
            }
            return lines;
        }
    }

    private EventSimulator() {}

    static Result simulate(ContentPack pack, EventsOptions options) {
        Objects.requireNonNull(pack, "pack");
        Objects.requireNonNull(options, "options");

        TreeMap<EventId, Long> counts = new TreeMap<>();
        TreeMap<EventId, Integer> runsWith = new TreeMap<>();
        for (EventDef def : pack.events().events().values()) {
            if (!def.deprecated()) {
                counts.put(def.id(), 0L);
                runsWith.put(def.id(), 0);
            }
        }

        int totalCountries = 0;
        long totalFired = 0;
        long totalChoicesResolved = 0;
        long totalEffectsSkipped = 0;
        WorldSizeInput sizeInput = WorldSizeInput.of(options.players(), options.npcShare());

        for (int run = 0; run < options.runs(); run++) {
            long worldSeed = options.seed() + run;
            StartWorld startWorld = WorldGenerator.generate(Rng.of(worldSeed), pack, sizeInput, options.corridor());
            WorldState state = WorldStates.of(worldSeed, pack, startWorld);
            totalCountries += state.countries().size();

            TreeSet<EventId> seenInRun = new TreeSet<>();
            for (int year = 0; year < options.years(); year++) {
                TurnResult turn = TurnPipeline.resolve(state, pack);
                for (GameEvent event : turn.events()) {
                    switch (event.type()) {
                        case GameEvent.TYPE_EVENT_FIRED -> {
                            totalFired++;
                            String rawId = event.data().get("event_id");
                            if (rawId != null) {
                                EventId id = new EventId(rawId);
                                counts.merge(id, 1L, Long::sum);
                                seenInRun.add(id);
                            }
                        }
                        case GameEvent.TYPE_EVENT_CHOICE_RESOLVED -> totalChoicesResolved++;
                        case GameEvent.TYPE_EFFECT_SKIPPED -> totalEffectsSkipped++;
                        default -> {}
                    }
                }
                state = turn.newState();
            }
            for (EventId id : seenInRun) {
                runsWith.merge(id, 1, Integer::sum);
            }
        }

        List<EventStats> stats = new ArrayList<>();
        for (EventDef def : pack.events().events().values()) {
            if (!def.deprecated()) {
                stats.add(new EventStats(
                        def.id(),
                        def.scope(),
                        def.trigger(),
                        counts.getOrDefault(def.id(), 0L),
                        runsWith.getOrDefault(def.id(), 0)));
            }
        }
        stats.sort(Comparator.comparingLong(EventStats::totalFired).reversed().thenComparing(EventStats::id));

        return new Result(
                pack.hash(), options, totalCountries, totalFired, totalChoicesResolved, totalEffectsSkipped, stats);
    }

    private static String formatTrigger(EventTrigger trigger) {
        return switch (trigger) {
            case EventTrigger.Pool(var pool) -> "pool:" + pool.key();
            case EventTrigger.Signal(var signal) -> "on:" + signal.key();
            case EventTrigger.Queued ignored -> "queued";
            case EventTrigger.Watch(int bp) -> "watch:" + bp + "bp";
        };
    }

    private static String format1(double value) {
        return String.format(Locale.ROOT, "%.1f", value);
    }

    private static String format2(double value) {
        return String.format(Locale.ROOT, "%.2f", value);
    }
}
