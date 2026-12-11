package kolo.engine.order;

import java.util.Objects;
import kolo.engine.content.BuildingId;
import kolo.engine.content.event.EventChoiceId;
import kolo.engine.error.Checks;
import kolo.engine.state.BudgetAllocation;
import kolo.engine.state.EventInstanceId;
import kolo.engine.state.ProvinceId;
import kolo.engine.util.Fixed;

/**
 * Наказ держави на поточний хід (GD §6, §7, ADR 0018).
 *
 * <p>Недійсний наказ під час {@link kolo.engine.turn.TurnPipeline#resolve} не кидає винятку, а породжує подію
 * {@link kolo.engine.turn.GameEvent#TYPE_ORDER_FAILED}.
 */
public sealed interface Order
        permits Order.EventChoice,
                Order.SetBudget,
                Order.EconomicReform,
                Order.Build,
                Order.DevelopCity,
                Order.Colonize {

    /**
     * Вибір варіанта в події минулого року (GD §26.4, ADR 0018).
     *
     * @param eventInstanceId id очікуваної події ({@code evt_N})
     * @param choiceId id обраного варіанта
     */
    record EventChoice(EventInstanceId eventInstanceId, EventChoiceId choiceId) implements Order {
        public EventChoice {
            Objects.requireNonNull(eventInstanceId, "eventInstanceId");
            Objects.requireNonNull(choiceId, "choiceId");
        }
    }

    /**
     * Зміна розподілу бюджету й податкової ставки держави (GD §7.1).
     *
     * <p>Межі податкової ставки з контенту ({@code economy.tax.min_bp..max_bp}) перевіряються у фазі економіки: вихід
     * за межі породжує {@link kolo.engine.turn.GameEvent#TYPE_ORDER_FAILED}.
     *
     * @param budget новий розподіл бюджету в bp (сума 10 000)
     * @param taxRateBp нова податкова ставка в bp ({@code 0..10_000})
     */
    record SetBudget(BudgetAllocation budget, int taxRateBp) implements Order {
        public SetBudget {
            Objects.requireNonNull(budget, "budget");
            Checks.inRange("order.set_budget.tax_rate_bp", taxRateBp, 0, Fixed.BP_SCALE);
        }
    }

    /**
     * Оголошення економічної реформи перед 5-річним колесом економічного циклу (GD §7.2): вкладення зі скарбниці
     * дають перевагу на колесі ціною короткого спаду стабільності.
     *
     * @param level рівень вкладень ({@code ≥ 1}); верхня межа — довжина {@code wheel.investment_curve} контенту
     */
    record EconomicReform(int level) implements Order {
        public EconomicReform {
            Checks.inRange("order.economic_reform.level", level, 1, Integer.MAX_VALUE);
        }
    }

    /**
     * Будівництво будівлі у власній провінції (GD §8.1). Умови перевіряє фаза будівництва.
     *
     * @param province провінція
     * @param building будівля з контенту
     */
    record Build(ProvinceId province, BuildingId building) implements Order {
        public Build {
            Objects.requireNonNull(province, "province");
            Objects.requireNonNull(building, "building");
        }
    }

    /**
     * Розвиток міста у власній провінції на один рівень урбанізації (GD §8.2).
     *
     * @param province провінція
     */
    record DevelopCity(ProvinceId province) implements Order {
        public DevelopCity {
            Objects.requireNonNull(province, "province");
        }
    }

    /**
     * Колонізація нічийної провінції поруч із власною (GD §8.4).
     *
     * @param province нічийна провінція
     */
    record Colonize(ProvinceId province) implements Order {
        public Colonize {
            Objects.requireNonNull(province, "province");
        }
    }
}
