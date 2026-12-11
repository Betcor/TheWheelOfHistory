package kolo.engine.state;

import java.util.EnumMap;
import java.util.Objects;
import kolo.engine.error.Checks;
import kolo.engine.util.Fixed;

/**
 * Розподіл бюджету держави за напрямами в базисних пунктах (GD §7.1): кожна частка {@code 0..10_000}, сума рівно
 * {@value Fixed#BP_SCALE}.
 */
public record BudgetAllocation(
        int armyBp, int defenseBp, int scienceBp, int socialBp, int infrastructureBp, int intelBp, int reserveBp) {

    public BudgetAllocation {
        Checks.inRange("budget.army", armyBp, 0, Fixed.BP_SCALE);
        Checks.inRange("budget.defense", defenseBp, 0, Fixed.BP_SCALE);
        Checks.inRange("budget.science", scienceBp, 0, Fixed.BP_SCALE);
        Checks.inRange("budget.social", socialBp, 0, Fixed.BP_SCALE);
        Checks.inRange("budget.infrastructure", infrastructureBp, 0, Fixed.BP_SCALE);
        Checks.inRange("budget.intel", intelBp, 0, Fixed.BP_SCALE);
        Checks.inRange("budget.reserve", reserveBp, 0, Fixed.BP_SCALE);
        int sum = armyBp + defenseBp + scienceBp + socialBp + infrastructureBp + intelBp + reserveBp;
        Checks.inRange("budget.sum", sum, Fixed.BP_SCALE, Fixed.BP_SCALE);
    }

    /** Частка вказаного напряму в bp. */
    public int bp(BudgetCategory category) {
        Objects.requireNonNull(category, "category");
        return switch (category) {
            case ARMY -> armyBp;
            case DEFENSE -> defenseBp;
            case SCIENCE -> scienceBp;
            case SOCIAL -> socialBp;
            case INFRASTRUCTURE -> infrastructureBp;
            case INTEL -> intelBp;
            case RESERVE -> reserveBp;
        };
    }

    /**
     * Ділить річний дохід {@code revenue} за напрямами методом найбільших залишків ({@link Fixed#distribute}): сума
     * часток завжди дорівнює {@code revenue}, нульова частка отримує 0.
     */
    public EnumMap<BudgetCategory, Long> distribute(long revenue) {
        Checks.inRange("budget.revenue", revenue, 0, Long.MAX_VALUE);
        long[] weights = {armyBp, defenseBp, scienceBp, socialBp, infrastructureBp, intelBp, reserveBp};
        long[] shares = Fixed.distribute(revenue, weights);
        EnumMap<BudgetCategory, Long> result = new EnumMap<>(BudgetCategory.class);
        BudgetCategory[] categories = BudgetCategory.values();
        for (int i = 0; i < categories.length; i++) {
            result.put(categories[i], shares[i]);
        }
        return result;
    }
}
