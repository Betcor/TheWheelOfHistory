package kolo.engine.system.economy;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import kolo.engine.content.EconomyDef;
import kolo.engine.content.WheelBalanceDef;
import kolo.engine.modifier.Modifier;
import kolo.engine.modifier.ModifierTarget;
import kolo.engine.modifier.Modifiers;
import kolo.engine.rng.Rng;
import kolo.engine.state.CountryStats;
import kolo.engine.wheel.Advantage;
import kolo.engine.wheel.AppliedModifier;
import kolo.engine.wheel.Sector;
import kolo.engine.wheel.Wheel;
import kolo.engine.wheel.WheelKind;
import kolo.engine.wheel.WheelSpin;

/**
 * 5-річне колесо економічного циклу (GD §7.2): визначає тренд росту ВВП держави на наступні 5 років.
 *
 * <p>Перевага складається з модифікаторів {@code wheel:economic_cycle}, стабільності, ІЛР й вкладень у реформу.
 */
public final class EconomicCycleWheel {

    /** Тип колеса економічного циклу в модифікаторах і записах коліс. */
    public static final WheelKind KIND = new WheelKind("economic_cycle");

    private EconomicCycleWheel() {}

    /** Обчислює перевагу колеса економічного циклу з поясненнями внесків. */
    public static Advantage advantage(
            EconomyDef.Cycle cycle,
            WheelBalanceDef wheelBalance,
            CountryStats effective,
            List<Modifier> modifiers,
            int reformLevel,
            int turn) {
        Objects.requireNonNull(cycle, "cycle");
        Objects.requireNonNull(wheelBalance, "wheelBalance");
        Objects.requireNonNull(effective, "effective");
        Objects.requireNonNull(modifiers, "modifiers");

        List<AppliedModifier> contributions =
                new ArrayList<>(Modifiers.contributions(modifiers, ModifierTarget.wheel(KIND), turn));

        int stabDelta =
                Math.floorDiv((effective.stability() - cycle.stabilityNeutral()) * cycle.stabilityAdvantagePer10(), 10);
        if (stabDelta != 0) {
            contributions.add(new AppliedModifier("stat:stability", "wheel.advantage.stat.stability", stabDelta));
        }

        int hdiDelta = Math.floorDiv((effective.hdi() - cycle.hdiNeutral()) * cycle.hdiAdvantagePer10(), 10);
        if (hdiDelta != 0) {
            contributions.add(new AppliedModifier("stat:hdi", "wheel.advantage.stat.hdi", hdiDelta));
        }

        if (reformLevel > 0) {
            int reformAdv = wheelBalance.investmentAdvantage(reformLevel);
            if (reformAdv != 0) {
                contributions.add(new AppliedModifier("economic_reform", "wheel.advantage.economic_reform", reformAdv));
            }
        }

        return Advantage.of(contributions);
    }

    /** Сектори колеса в порядку контенту. */
    public static List<Sector<EconomyDef.TrendSector>> sectors(EconomyDef.Cycle cycle) {
        Objects.requireNonNull(cycle, "cycle");
        List<Sector<EconomyDef.TrendSector>> result =
                new ArrayList<>(cycle.sectors().size());
        for (EconomyDef.TrendSector sector : cycle.sectors()) {
            result.add(new Sector<>(
                    sector.trend().key(), sector.weight(), sector, sector.quality(), sector.tier(), List.of()));
        }
        return List.copyOf(result);
    }

    /** Крутить колесо економічного циклу із заданою перевагою. */
    public static WheelSpin<EconomyDef.TrendSector> spin(
            Rng rng, EconomyDef.Cycle cycle, WheelBalanceDef wheelBalance, Advantage advantage, int turn) {
        Objects.requireNonNull(rng, "rng");
        Objects.requireNonNull(cycle, "cycle");
        Objects.requireNonNull(wheelBalance, "wheelBalance");
        Objects.requireNonNull(advantage, "advantage");
        return Wheel.spin(rng, KIND, sectors(cycle), advantage, wheelBalance.strength(KIND), turn, null);
    }
}
