package kolo.engine.system.construction;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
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
 * Колесо колонізації нічийної провінції (GD §8.4): успіх, провал, опір місцевих чи міжнародний скандал.
 *
 * <p>Перевага складається з модифікаторів {@code wheel:colonization} і стабільності.
 */
public final class ColonizationWheel {

    /** Тип колеса колонізації в модифікаторах і записах коліс. */
    public static final WheelKind KIND = new WheelKind("colonization");

    /** Результат колеса колонізації; порядок — від найгіршого. */
    public enum Outcome {
        SCANDAL,
        RESISTANCE,
        FAILURE,
        SUCCESS;

        /** Ключ сектора в контенті. */
        public String key() {
            return name().toLowerCase(Locale.ROOT);
        }

        static Outcome of(String key) {
            return valueOf(key.toUpperCase(Locale.ROOT));
        }
    }

    private ColonizationWheel() {}

    /**
     * Перевага колеса колонізації з поясненнями внесків.
     *
     * @param stability ефективна стабільність держави
     */
    public static Advantage advantage(
            BuildingsDef.ColonizationDef def, int stability, List<Modifier> modifiers, int turn) {
        Objects.requireNonNull(def, "def");
        Objects.requireNonNull(modifiers, "modifiers");
        BuildingsDef.ColonizationAdvantage adv = def.advantage();
        List<AppliedModifier> contributions =
                new ArrayList<>(Modifiers.contributions(modifiers, ModifierTarget.wheel(KIND), turn));
        int stabDelta = Math.floorDiv((stability - adv.stabilityNeutral()) * adv.stabilityPer10(), 10);
        if (stabDelta != 0) {
            contributions.add(new AppliedModifier("stat:stability", "wheel.advantage.stat.stability", stabDelta));
        }
        return Advantage.of(contributions);
    }

    /** Сектори колеса в порядку контенту. */
    public static List<Sector<Outcome>> sectors(BuildingsDef.ColonizationDef def) {
        Objects.requireNonNull(def, "def");
        return ConstructionWheel.toSectors(def.sectors(), Outcome::of);
    }

    /** Крутить колесо колонізації із заданою перевагою. */
    public static WheelSpin<Outcome> spin(
            Rng rng, BuildingsDef.ColonizationDef def, WheelBalanceDef wheelBalance, Advantage advantage, int turn) {
        Objects.requireNonNull(rng, "rng");
        Objects.requireNonNull(wheelBalance, "wheelBalance");
        Objects.requireNonNull(advantage, "advantage");
        return Wheel.spin(rng, KIND, sectors(def), advantage, wheelBalance.strength(KIND), turn, null);
    }
}
