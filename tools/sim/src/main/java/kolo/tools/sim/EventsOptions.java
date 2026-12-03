package kolo.tools.sim;

import java.nio.file.Path;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import kolo.engine.state.NpcShare;
import kolo.engine.state.PowerCorridor;
import kolo.engine.state.WorldLimits;

/**
 * Параметри команди {@code events}: лінтер ({@code --check}) або симуляція ({@code --simulate <років>}).
 *
 * @param mode режим роботи
 * @param years скільки років симулювати (для {@link Mode#SIMULATE})
 * @param runs скільки незалежних світів прогнати (для {@link Mode#SIMULATE})
 * @param seed початковий seed; світ {@code i} отримує {@code seed + i}
 * @param players кількість гравців у симульованому світі
 * @param npcShare частка NPC-держав
 * @param corridor коридор бюджету сили
 * @param content каталог з YAML-файлами контенту; порожньо — вбудований контент
 */
record EventsOptions(
        Mode mode,
        int years,
        int runs,
        long seed,
        int players,
        NpcShare npcShare,
        PowerCorridor corridor,
        Optional<Path> content) {

    enum Mode {
        CHECK,
        SIMULATE
    }

    static final int MIN_YEARS = 1;
    static final int MAX_YEARS = 10_000;
    static final int MIN_RUNS = 1;
    static final int MAX_RUNS = 10_000;
    static final int DEFAULT_RUNS = 20;
    static final long DEFAULT_SEED = 1L;
    static final int DEFAULT_PLAYERS = CountryOptions.DEFAULT_PLAYERS;
    static final NpcShare DEFAULT_NPC_SHARE = CountryOptions.DEFAULT_NPC_SHARE;

    EventsOptions {
        Objects.requireNonNull(mode, "mode");
        Objects.requireNonNull(npcShare, "npcShare");
        Objects.requireNonNull(corridor, "corridor");
        Objects.requireNonNull(content, "content");
    }

    static EventsOptions check(Optional<Path> content) {
        return new EventsOptions(
                Mode.CHECK, 0, 0, DEFAULT_SEED, DEFAULT_PLAYERS, DEFAULT_NPC_SHARE, PowerCorridor.DEFAULT, content);
    }

    static EventsOptions simulate(
            int years,
            int runs,
            long seed,
            int players,
            NpcShare npcShare,
            PowerCorridor corridor,
            Optional<Path> content) {
        return new EventsOptions(Mode.SIMULATE, years, runs, seed, players, npcShare, corridor, content);
    }

    /**
     * @param args параметри після команди {@code events}
     * @throws UsageException якщо режим не задано, параметри суперечливі або невалідні
     */
    static EventsOptions parse(List<String> args) {
        boolean check = false;
        Integer years = null;
        Integer runs = null;
        Long seed = null;
        Integer players = null;
        NpcShare npcShare = null;
        PowerCorridor corridor = null;
        Path content = null;

        for (int i = 0; i < args.size(); i++) {
            String option = args.get(i);
            switch (option) {
                case "--check" -> {
                    if (check) {
                        throw new UsageException("error.usage.duplicate_option", option);
                    }
                    check = true;
                }
                case "--simulate" -> {
                    once(option, years);
                    years = parseInt(option, value(args, ++i, option), MIN_YEARS, MAX_YEARS);
                }
                case "--runs" -> {
                    once(option, runs);
                    runs = parseInt(option, value(args, ++i, option), MIN_RUNS, MAX_RUNS);
                }
                case "--seed" -> {
                    once(option, seed);
                    seed = parseLong(option, value(args, ++i, option));
                }
                case "--players" -> {
                    once(option, players);
                    players = parseInt(
                            option, value(args, ++i, option), WorldLimits.MIN_PLAYERS, WorldLimits.MAX_PLAYERS);
                }
                case "--npc" -> {
                    once(option, npcShare);
                    npcShare = parseNpcShare(value(args, ++i, option));
                }
                case "--corridor" -> {
                    once(option, corridor);
                    corridor = parseCorridor(value(args, ++i, option));
                }
                case "--content" -> {
                    once(option, content);
                    content = Path.of(value(args, ++i, option));
                }
                default -> throw new UsageException("error.usage.unknown_option", option);
            }
        }

        if (check && years != null) {
            throw new UsageException("error.usage.events_conflicting_modes");
        }
        if (!check && years == null) {
            throw new UsageException("error.usage.events_missing_mode");
        }
        if (check) {
            if (runs != null) {
                throw new UsageException("error.usage.option_only_for_simulate", "--runs");
            }
            if (seed != null) {
                throw new UsageException("error.usage.option_only_for_simulate", "--seed");
            }
            if (players != null) {
                throw new UsageException("error.usage.option_only_for_simulate", "--players");
            }
            if (npcShare != null) {
                throw new UsageException("error.usage.option_only_for_simulate", "--npc");
            }
            if (corridor != null) {
                throw new UsageException("error.usage.option_only_for_simulate", "--corridor");
            }
            return check(Optional.ofNullable(content));
        }

        return simulate(
                years,
                runs == null ? DEFAULT_RUNS : runs,
                seed == null ? DEFAULT_SEED : seed,
                players == null ? DEFAULT_PLAYERS : players,
                npcShare == null ? DEFAULT_NPC_SHARE : npcShare,
                corridor == null ? PowerCorridor.DEFAULT : corridor,
                Optional.ofNullable(content));
    }

    private static NpcShare parseNpcShare(String value) {
        for (NpcShare share : NpcShare.values()) {
            if (share.key().equals(value)) {
                return share;
            }
        }
        throw new UsageException("error.usage.unknown_npc_share", value);
    }

    private static PowerCorridor parseCorridor(String value) {
        for (PowerCorridor corridor : PowerCorridor.values()) {
            if (corridor.key().equals(value)) {
                return corridor;
            }
        }
        throw new UsageException("error.usage.unknown_corridor", value);
    }

    private static void once(String option, Object current) {
        if (current != null) {
            throw new UsageException("error.usage.duplicate_option", option);
        }
    }

    private static String value(List<String> args, int index, String option) {
        if (index >= args.size() || args.get(index).startsWith("--")) {
            throw new UsageException("error.usage.missing_value", option);
        }
        return args.get(index);
    }

    private static long parseLong(String option, String value) {
        try {
            return Long.parseLong(value);
        } catch (NumberFormatException e) {
            throw new UsageException("error.usage.not_a_number", option, value);
        }
    }

    private static int parseInt(String option, String value, int min, int max) {
        long parsed = parseLong(option, value);
        if (parsed < min || parsed > max) {
            throw new UsageException("error.usage.out_of_range", option, value, min, max);
        }
        return (int) parsed;
    }
}
