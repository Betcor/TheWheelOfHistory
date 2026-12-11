package kolo.engine.system.economy;

import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Optional;
import java.util.TreeMap;
import kolo.engine.content.EconomyDef;
import kolo.engine.content.WheelBalanceDef;
import kolo.engine.content.event.EventVisibility;
import kolo.engine.modifier.Modifier;
import kolo.engine.modifier.ModifierSource;
import kolo.engine.modifier.ModifierTarget;
import kolo.engine.modifier.Modifiers;
import kolo.engine.modifier.SourceKind;
import kolo.engine.order.Order;
import kolo.engine.rng.Rng;
import kolo.engine.state.BudgetCategory;
import kolo.engine.state.Country;
import kolo.engine.state.CountryId;
import kolo.engine.state.CountryStats;
import kolo.engine.state.EventTarget;
import kolo.engine.state.Province;
import kolo.engine.state.RollId;
import kolo.engine.state.Stat;
import kolo.engine.state.TechBranch;
import kolo.engine.state.WorldState;
import kolo.engine.turn.GameEvent;
import kolo.engine.turn.TurnContext;
import kolo.engine.turn.TurnPhase;
import kolo.engine.wheel.Advantage;
import kolo.engine.wheel.WheelSpin;

/**
 * Фаза економіки (GD §6.2 п. 3, §5.2, §7.1–7.2):
 *
 * <ol>
 *   <li>Застосовує накази {@link Order.SetBudget} і {@link Order.EconomicReform} (недійсні → {@code ORDER_FAILED}).
 *   <li>Кожні 5 років ({@code turn % interval_years == 0}) крутить колесо економічного циклу для кожної держави.
 *   <li>Виконує щорічний розрахунок: дохід, розподіл бюджету, поповнення скарбниці з резерву, ріст ВВП, тяжіння
 *       стабільності до цілі, повільну зміну ІЛР і перерахунок наукового потенціалу.
 * </ol>
 *
 * <p>Порядок обробки держав — строго за {@link CountryId} за зростанням.
 */
public final class EconomyPhase implements TurnPhase {

    @Override
    public void apply(WorldState draft, TurnContext ctx) {
        EconomyDef eco = ctx.content().economy();
        WheelBalanceDef wheelBalance = ctx.content().balance().wheel();
        boolean cycleYear = ctx.turn() % eco.cycle().intervalYears() == 0;

        TreeMap<CountryId, Long> populations = populationByCountry(draft);

        for (var entry : ctx.orders().entrySet()) {
            if (!draft.countries().containsKey(entry.getKey())) {
                for (Order order : entry.getValue()) {
                    if (order instanceof Order.SetBudget) {
                        orderFailed(ctx, entry.getKey(), "set_budget", "unknown_country");
                    } else if (order instanceof Order.EconomicReform) {
                        orderFailed(ctx, entry.getKey(), "economic_reform", "unknown_country");
                    }
                }
            }
        }

        for (Country country : draft.countries().values()) {
            int reformLevel = applyOrders(country, eco, wheelBalance, cycleYear, ctx);

            if (cycleYear) {
                spinCycleWheel(country, eco, wheelBalance, reformLevel, ctx);
            }

            long totalPopK = populations.getOrDefault(country.id(), 0L);
            DevelopmentEffects effects = DevelopmentEffects.of(
                    ownedProvinces(draft, country.id()), ctx.content().buildings());
            applyAnnualCalculation(country, eco, totalPopK, effects, ctx);
        }
    }

    private static List<Province> ownedProvinces(WorldState state, CountryId owner) {
        List<Province> owned = new ArrayList<>();
        for (Province province : state.provinces().values()) {
            if (province.owner().isPresent() && province.owner().get().equals(owner)) {
                owned.add(province);
            }
        }
        return owned;
    }

    private static TreeMap<CountryId, Long> populationByCountry(WorldState state) {
        TreeMap<CountryId, Long> totals = new TreeMap<>();
        for (Province province : state.provinces().values()) {
            if (province.owner().isPresent()) {
                CountryId owner = province.owner().get();
                totals.merge(owner, (long) province.populationK(), Math::addExact);
            }
        }
        return totals;
    }

    private static int applyOrders(
            Country country, EconomyDef eco, WheelBalanceDef wheelBalance, boolean cycleYear, TurnContext ctx) {
        List<Order> orders = ctx.orders().getOrDefault(country.id(), List.of());
        int reformLevel = 0;

        for (Order order : orders) {
            if (order instanceof Order.SetBudget setBudget) {
                int taxRate = setBudget.taxRateBp();
                if (taxRate < eco.tax().minBp() || taxRate > eco.tax().maxBp()) {
                    orderFailed(ctx, country.id(), "set_budget", "tax_rate_out_of_range");
                } else {
                    country.setBudget(setBudget.budget());
                    country.setTaxRateBp(taxRate);
                }
            } else if (order instanceof Order.EconomicReform reform) {
                if (!cycleYear) {
                    orderFailed(ctx, country.id(), "economic_reform", "not_cycle_year");
                    continue;
                }
                if (reformLevel > 0) {
                    orderFailed(ctx, country.id(), "economic_reform", "duplicate_reform");
                    continue;
                }
                int level = reform.level();
                if (level > wheelBalance.maxInvestments()) {
                    orderFailed(ctx, country.id(), "economic_reform", "invalid_level");
                    continue;
                }
                long cost = EconomyCalculator.reformCost(eco.cycle(), country.gdp(), level);
                if (country.treasury() < cost) {
                    orderFailed(ctx, country.id(), "economic_reform", "insufficient_treasury");
                    continue;
                }
                country.setTreasury(country.treasury() - cost);
                reformLevel = level;
                int penalty = eco.cycle().reformStabilityPenalty() * level;
                if (penalty != 0) {
                    int expiresAt = ctx.turn() + eco.cycle().reformStabilityDuration() - 1;
                    country.modifiers()
                            .add(new Modifier(
                                    "economic_reform_" + ctx.turn() + "_" + ctx.nextSeq(),
                                    new ModifierSource(SourceKind.ECONOMY, "economic_reform"),
                                    ModifierTarget.stat(Stat.STABILITY),
                                    penalty,
                                    expiresAt,
                                    "modifier.economic_reform"));
                }
                TreeMap<String, String> data = new TreeMap<>();
                data.put("level", Integer.toString(level));
                data.put("cost", Long.toString(cost));
                data.put("advantage", Integer.toString(wheelBalance.investmentAdvantage(level)));
                data.put("stability_penalty", Integer.toString(penalty));
                ctx.addEvent(new GameEvent(
                        ctx.nextEventId(),
                        ctx.turn(),
                        null,
                        GameEvent.TYPE_ECONOMIC_REFORM,
                        EventVisibility.PUBLIC,
                        List.of(country.id()),
                        Optional.of(new EventTarget.Country(country.id())),
                        data,
                        List.of(),
                        2,
                        List.of("economy", "reform")));
            }
        }
        return reformLevel;
    }

    private static void spinCycleWheel(
            Country country, EconomyDef eco, WheelBalanceDef wheelBalance, int reformLevel, TurnContext ctx) {
        CountryStats effective = Modifiers.effective(country.baseStats(), country.modifiers(), ctx.turn());
        Advantage advantage = EconomicCycleWheel.advantage(
                eco.cycle(), wheelBalance, effective, country.modifiers(), reformLevel, ctx.turn());
        Rng rng = ctx.rng().fork("economy:" + country.id().value());
        WheelSpin<EconomyDef.TrendSector> spin =
                EconomicCycleWheel.spin(rng, eco.cycle(), wheelBalance, advantage, ctx.turn());
        RollId rollId = ctx.recordRoll(spin.record());
        EconomyDef.TrendSector outcome = spin.outcome().value();
        country.setEconomicTrend(outcome.trend(), ctx.turn());

        TreeMap<String, String> data = new TreeMap<>();
        data.put("trend", outcome.trend().key());
        data.put("gdp_growth_bp", Integer.toString(outcome.gdpGrowthBp()));
        data.put("reform_level", Integer.toString(reformLevel));
        ctx.addEvent(new GameEvent(
                ctx.nextEventId(),
                ctx.turn(),
                null,
                GameEvent.TYPE_ECONOMIC_CYCLE,
                EventVisibility.PUBLIC,
                List.of(country.id()),
                Optional.of(new EventTarget.Country(country.id())),
                data,
                List.of(rollId),
                2,
                List.of("economy", "cycle")));
    }

    private static void applyAnnualCalculation(
            Country country, EconomyDef eco, long totalPopulationK, DevelopmentEffects effects, TurnContext ctx) {
        CountryStats effective = Modifiers.effective(country.baseStats(), country.modifiers(), ctx.turn());

        int efficiencyBp = EconomyCalculator.taxEfficiencyBp(eco.tax(), effective.stability());
        long revenue = EconomyCalculator.annualRevenue(effective.gdp(), country.taxRateBp(), efficiencyBp);
        EnumMap<BudgetCategory, Long> shares = country.budget().distribute(revenue);
        long reserve = shares.get(BudgetCategory.RESERVE);
        country.setTreasury(Math.addExact(country.treasury(), reserve));

        int devEconomy = country.startDevelopment().getOrDefault(TechBranch.ECONOMY, 0);
        int growthBp = EconomyCalculator.gdpGrowthBp(
                eco,
                country.economicTrend(),
                country.budget(),
                country.taxRateBp(),
                devEconomy,
                effective.hdi(),
                effects);
        long nextGdp = EconomyCalculator.nextGdp(country.gdp(), growthBp);
        country.setGdp(nextGdp);
        country.setGdpPerCapita(EconomyCalculator.gdpPerCapita(nextGdp, totalPopulationK));

        int targetStability =
                EconomyCalculator.targetStability(eco, effective, country.budget(), country.taxRateBp(), effects);
        int nextStability = EconomyCalculator.nextStability(
                country.stability(), targetStability, eco.stability().pullStepBp());
        country.setStability(nextStability);

        int hdiDelta = EconomyCalculator.hdiDeltaHundredths(eco, effective, country.budget(), effects);
        EconomyCalculator.HdiUpdate hdiUpdate =
                EconomyCalculator.nextHdi(country.hdi(), country.hdiProgress(), hdiDelta);
        country.setHdi(hdiUpdate.hdi());
        country.setHdiProgress(hdiUpdate.progress());

        int devScience = country.startDevelopment().getOrDefault(TechBranch.ENERGY_SCIENCE, 0);
        int nextScience = EconomyCalculator.nextScience(
                eco.science(), effective.hdi(), country.budget().scienceBp(), devScience, effects);
        country.setScience(nextScience);

        TreeMap<String, String> data = new TreeMap<>();
        data.put("efficiency_bp", Integer.toString(efficiencyBp));
        data.put("gdp", Long.toString(nextGdp));
        data.put("gdp_growth_bp", Integer.toString(growthBp));
        data.put("hdi", Integer.toString(hdiUpdate.hdi()));
        data.put("reserve", Long.toString(reserve));
        data.put("revenue", Long.toString(revenue));
        data.put("science", Integer.toString(nextScience));
        data.put("stability", Integer.toString(nextStability));
        data.put("stability_target", Integer.toString(targetStability));
        data.put("tax_rate_bp", Integer.toString(country.taxRateBp()));
        data.put("treasury", Long.toString(country.treasury()));
        data.put("trend", country.economicTrend().key());
        ctx.addEvent(new GameEvent(
                ctx.nextEventId(),
                ctx.turn(),
                null,
                GameEvent.TYPE_ECONOMY_YEARLY,
                EventVisibility.INVOLVED,
                List.of(country.id()),
                Optional.of(new EventTarget.Country(country.id())),
                data,
                List.of(),
                1,
                List.of("economy")));
    }

    private static void orderFailed(TurnContext ctx, CountryId countryId, String orderType, String reason) {
        TreeMap<String, String> data = new TreeMap<>();
        data.put("order_type", orderType);
        data.put("reason", reason);
        ctx.addEvent(new GameEvent(
                ctx.nextEventId(),
                ctx.turn(),
                null,
                GameEvent.TYPE_ORDER_FAILED,
                EventVisibility.SECRET,
                List.of(countryId),
                Optional.of(new EventTarget.Country(countryId)),
                data,
                List.of(),
                1,
                List.of("order_failed")));
    }
}
