package kolo.engine.system.economy;

import java.util.Collection;
import java.util.Objects;
import kolo.engine.content.BuildingId;
import kolo.engine.content.BuildingsDef;
import kolo.engine.state.Province;

/**
 * Сумарні щорічні ефекти будівель і урбанізації провінцій держави (GD §5.3). Додаються у формулах економіки перед
 * обмеженнями (clamp).
 */
public record DevelopmentEffects(int gdpGrowthBp, int science, int stability, int hdiHundredths) {

    /** Без ефектів. */
    public static final DevelopmentEffects ZERO = new DevelopmentEffects(0, 0, 0, 0);

    /**
     * Сума ефектів усіх будівель і {@code (urbanization − 1) × effects_per_level} за наданими провінціями.
     *
     * @param provinces провінції держави
     */
    public static DevelopmentEffects of(Collection<Province> provinces, BuildingsDef def) {
        Objects.requireNonNull(provinces, "provinces");
        Objects.requireNonNull(def, "def");
        BuildingsDef.Effects perLevel = def.urbanization().effectsPerLevel();
        long gdp = 0;
        long science = 0;
        long stability = 0;
        long hdi = 0;
        for (Province province : provinces) {
            int levels = province.urbanization() - 1;
            gdp += (long) levels * perLevel.gdpGrowthBp();
            science += (long) levels * perLevel.science();
            stability += (long) levels * perLevel.stability();
            hdi += (long) levels * perLevel.hdiHundredths();
            for (BuildingId id : province.buildings()) {
                BuildingsDef.Effects effects = def.building(id).effects();
                gdp += effects.gdpGrowthBp();
                science += effects.science();
                stability += effects.stability();
                hdi += effects.hdiHundredths();
            }
        }
        return new DevelopmentEffects(clampInt(gdp), clampInt(science), clampInt(stability), clampInt(hdi));
    }

    private static int clampInt(long value) {
        return Math.clamp(value, Integer.MIN_VALUE, Integer.MAX_VALUE);
    }
}
