package kolo.engine.content;

import java.util.Arrays;
import java.util.List;
import java.util.TreeMap;
import kolo.engine.state.BudgetAllocation;
import kolo.engine.state.EconomicTrend;
import kolo.engine.wheel.OutcomeTier;

/** Бюджет сили для тестових пакетів: кожен складник з вагою 1, нейтральна якість 50. */
public final class TestPower {

    public static final PowerBudgetDef BUDGET = budget(1);

    /** Таймери ходу тестових пакетів: живі 2 і 5 хв, асинхронні 12 і 24 год. */
    public static final TurnTimersDef TIMERS = new TurnTimersDef(List.of(120, 300), List.of(43_200, 86_400));

    /** Баланс рушія подій тестових пакетів. */
    public static final EventBalanceDef EVENTS = new EventBalanceDef(
            List.of(new EventBalanceDef.GlobalIntervalDef(3, 5_000), new EventBalanceDef.GlobalIntervalDef(5, 5_000)),
            new CountRange(1, 2),
            new CountRange(1, 1),
            3,
            10,
            25);

    /** Економіка тестових пакетів. */
    public static final EconomyDef ECONOMY = new EconomyDef(
            new EconomyDef.Initial(500, 60, 60, 20),
            new BudgetAllocation(2000, 1000, 1500, 2000, 1500, 500, 1500),
            new EconomyDef.Tax(2000, 500, 6000, 2000, 7000, 4000, 2500, 12_500, -60, -8),
            new EconomyDef.GdpGrowth(-1500, 1500, 1500, 80, 30, 50, 20),
            new EconomyDef.Stability(40, 3000, 3000, -5000, 2000, 5, 2500, 30),
            new EconomyDef.Hdi(2000, 50, 1500, 20, 25, -15, 30, -30, -200, 200),
            new EconomyDef.Science(5, 4, 10, 5),
            new EconomyDef.Cycle(
                    5,
                    50,
                    4,
                    50,
                    2,
                    200,
                    -3,
                    2,
                    List.of(
                            new EconomyDef.TrendSector(
                                    EconomicTrend.CRISIS, "Криза", "Спад.", 600, OutcomeTier.CRIT_FAIL, 5, -500),
                            new EconomyDef.TrendSector(
                                    EconomicTrend.RECESSION,
                                    "Рецесія",
                                    "Скорочення.",
                                    1400,
                                    OutcomeTier.FAIL,
                                    20,
                                    -200),
                            new EconomyDef.TrendSector(
                                    EconomicTrend.STAGNATION, "Стагнація", "Застій.", 2000, OutcomeTier.FAIL, 35, 0),
                            new EconomyDef.TrendSector(
                                    EconomicTrend.STABILITY,
                                    "Стабільність",
                                    "Спокійний ріст.",
                                    2600,
                                    OutcomeTier.PARTIAL,
                                    50,
                                    150),
                            new EconomyDef.TrendSector(
                                    EconomicTrend.GROWTH, "Ріст", "Пожвавлення.", 2400, OutcomeTier.SUCCESS, 75, 350),
                            new EconomyDef.TrendSector(
                                    EconomicTrend.BOOM,
                                    "Бум",
                                    "Піднесення.",
                                    1000,
                                    OutcomeTier.CRIT_SUCCESS,
                                    95,
                                    600))));

    /** Будівлі тестових пакетів: дві будівлі без прив'язки до ідеологій пакета, малі ефекти. */
    public static final BuildingsDef BUILDINGS = new BuildingsDef(
            new BuildingsDef.Urbanization(
                    List.of(100, 300, 800, 2000),
                    3,
                    2,
                    List.of(
                            new BuildingsDef.Develop(100, 2),
                            new BuildingsDef.Develop(200, 3),
                            new BuildingsDef.Develop(400, 4),
                            new BuildingsDef.Develop(800, 5)),
                    new BuildingsDef.Effects(5, 1, 0, 2)),
            List.of(
                    new BuildingsDef.BuildingDef(
                            new BuildingId("market"),
                            "economy",
                            100,
                            1,
                            BuildingsDef.Requirement.NONE,
                            new TreeMap<>(),
                            new BuildingsDef.Effects(5, 0, 0, 0)),
                    new BuildingsDef.BuildingDef(
                            new BuildingId("mine"),
                            "industry",
                            200,
                            2,
                            BuildingsDef.Requirement.DEPOSIT,
                            new TreeMap<>(),
                            new BuildingsDef.Effects(10, 0, 0, 0)),
                    new BuildingsDef.BuildingDef(
                            new BuildingId("trade_port"),
                            "economy",
                            150,
                            3,
                            BuildingsDef.Requirement.COAST,
                            new TreeMap<>(),
                            new BuildingsDef.Effects(5, 0, 0, 0))),
            new BuildingsDef.ConstructionWheelDef(
                    List.of(
                            new BuildingsDef.Sector("failure", 800, OutcomeTier.CRIT_FAIL, 5),
                            new BuildingsDef.Sector("overrun", 1200, OutcomeTier.FAIL, 25),
                            new BuildingsDef.Sector("delay", 2000, OutcomeTier.PARTIAL, 50),
                            new BuildingsDef.Sector("success", 6000, OutcomeTier.SUCCESS, 80)),
                    3000,
                    new BuildingsDef.ConstructionAdvantage(50, 4, 5, 1500, 5)),
            new BuildingsDef.ColonizationDef(
                    150,
                    40,
                    List.of(
                            new BuildingsDef.Sector("scandal", 1000, OutcomeTier.CRIT_FAIL, 5),
                            new BuildingsDef.Sector("resistance", 2500, OutcomeTier.FAIL, 25),
                            new BuildingsDef.Sector("failure", 1500, OutcomeTier.FAIL, 40),
                            new BuildingsDef.Sector("success", 5000, OutcomeTier.SUCCESS, 80)),
                    5,
                    5,
                    5,
                    new BuildingsDef.ColonizationAdvantage(50, 4)));

    private TestPower() {}

    /** Баланс тестового пакета з цим бюджетом: коридори гравців 50..200, NPC 25..400 % медіани. */
    public static BalanceDef balance(PowerBudgetDef power) {
        BalanceDef balance = TestContent.balance();
        return new BalanceDef(
                balance.wheel(),
                balance.streaks(),
                balance.corridors(),
                balance.generation(),
                balance.religion(),
                balance.world(),
                balance.resources(),
                power,
                balance.timers(),
                balance.events());
    }

    /** Усі складники з однаковою вагою, перевага 50 за 100 п. п., не більше 30. */
    public static PowerBudgetDef budget(int weight) {
        TreeMap<PowerComponent, Integer> weights = new TreeMap<>();
        Arrays.stream(PowerComponent.values()).forEach(component -> weights.put(component, weight));
        return new PowerBudgetDef(50, weights, 50, 30);
    }
}
