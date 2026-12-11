package kolo.engine.system.construction;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.function.Function;
import kolo.engine.content.BuildingsDef;
import kolo.engine.content.WheelBalanceDef;
import kolo.engine.modifier.Modifier;
import kolo.engine.modifier.ModifierTarget;
import kolo.engine.modifier.Modifiers;
import kolo.engine.rng.Rng;
import kolo.engine.wheel.Advantage;
import kolo.engine.wheel.AppliedModifier;
import kolo.engine.wheel.Sector;
import kolo.engine.wheel.Wheel;
import kolo.engine.wheel.WheelKind;
import kolo.engine.wheel.WheelSpin;

/**
 * Колесо завершення будівельного проєкту (GD §8.3): успіх, затримка, перевитрата чи провал.
 *
 * <p>Перевага складається з модифікаторів {@code wheel:construction}, стабільності, урбанізації провінції й частки
 * бюджету на інфраструктуру.
 */
public final class ConstructionWheel {

    /** Тип колеса будівництва в модифікаторах і записах коліс. */
    public static final WheelKind KIND = new WheelKind("construction");

    /** Результат колеса будівництва; порядок — від найгіршого. */
    public enum Outcome {
        FAILURE,
        OVERRUN,
        DELAY,
        SUCCESS;

        /** Ключ сектора в контенті. */
        public String key() {
            return name().toLowerCase(Locale.ROOT);
        }

        static Outcome of(String key) {
            return valueOf(key.toUpperCase(Locale.ROOT));
        }
    }

    private ConstructionWheel() {}

    /**
     * Перевага колеса будівництва з поясненнями внесків.
     *
     * @param stability ефективна стабільність держави
     * @param urbanization рівень урбанізації провінції проєкту
     * @param infrastructureBp частка бюджету на інфраструктуру, bp
     */
    public static Advantage advantage(
            BuildingsDef.ConstructionWheelDef def,
            int stability,
            int urbanization,
            int infrastructureBp,
            List<Modifier> modifiers,
            int turn) {
        Objects.requireNonNull(def, "def");
        Objects.requireNonNull(modifiers, "modifiers");
        BuildingsDef.ConstructionAdvantage adv = def.advantage();
        List<AppliedModifier> contributions =
                new ArrayList<>(Modifiers.contributions(modifiers, ModifierTarget.wheel(KIND), turn));
        int stabDelta = Math.floorDiv((stability - adv.stabilityNeutral()) * adv.stabilityPer10(), 10);
        if (stabDelta != 0) {
            contributions.add(new AppliedModifier("stat:stability", "wheel.advantage.stat.stability", stabDelta));
        }
        int urbDelta = (urbanization - 1) * adv.urbanizationPerLevel();
        if (urbDelta != 0) {
            contributions.add(new AppliedModifier("urbanization", "wheel.advantage.urbanization", urbDelta));
        }
        int infraDelta =
                Math.floorDiv((infrastructureBp - adv.infrastructureBaselineBp()) * adv.infrastructurePer1000(), 1000);
        if (infraDelta != 0) {
            contributions.add(
                    new AppliedModifier("budget:infrastructure", "wheel.advantage.budget.infrastructure", infraDelta));
        }
        return Advantage.of(contributions);
    }

    /** Сектори колеса в порядку контенту. */
    public static List<Sector<Outcome>> sectors(BuildingsDef.ConstructionWheelDef def) {
        Objects.requireNonNull(def, "def");
        return toSectors(def.sectors(), Outcome::of);
    }

    /** Крутить колесо будівництва із заданою перевагою. */
    public static WheelSpin<Outcome> spin(
            Rng rng,
            BuildingsDef.ConstructionWheelDef def,
            WheelBalanceDef wheelBalance,
            Advantage advantage,
            int turn) {
        Objects.requireNonNull(rng, "rng");
        Objects.requireNonNull(wheelBalance, "wheelBalance");
        Objects.requireNonNull(advantage, "advantage");
        return Wheel.spin(rng, KIND, sectors(def), advantage, wheelBalance.strength(KIND), turn, null);
    }

    static <T> List<Sector<T>> toSectors(List<BuildingsDef.Sector> defs, Function<String, T> outcome) {
        List<Sector<T>> result = new ArrayList<>(defs.size());
        for (BuildingsDef.Sector sector : defs) {
            result.add(new Sector<>(
                    sector.id(),
                    sector.weight(),
                    outcome.apply(sector.id()),
                    sector.quality(),
                    sector.tier(),
                    List.of()));
        }
        return List.copyOf(result);
    }
}
