package kolo.engine.content;

import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.SortedMap;
import java.util.TreeMap;
import java.util.TreeSet;
import kolo.engine.error.Checks;
import kolo.engine.error.ErrorCode;
import kolo.engine.error.ErrorDetails;
import kolo.engine.error.InvariantViolationException;
import kolo.engine.error.ValidationException;
import kolo.engine.util.Fixed;
import kolo.engine.wheel.OutcomeTier;
import kolo.engine.wheel.Wheel;

/**
 * Урбанізація, будівлі, колесо будівництва й колонізація (GD §5.3). Усі числа балансу живуть у {@code
 * buildings.yaml}.
 */
public record BuildingsDef(
        Urbanization urbanization,
        List<BuildingDef> buildings,
        ConstructionWheelDef constructionWheel,
        ColonizationDef colonization) {

    /** Максимальний рівень урбанізації провінції (мінімальний — 1). */
    public static final int MAX_LEVEL = 5;

    /** Кількість рівнів розвитку міста: з рівня 1 до {@link #MAX_LEVEL}. */
    public static final int DEVELOP_STEPS = MAX_LEVEL - 1;

    /** Сектори колеса будівництва від найгіршого до найкращого. */
    public static final List<String> CONSTRUCTION_SECTORS = List.of("failure", "overrun", "delay", "success");

    /** Сектори колеса колонізації від найгіршого до найкращого. */
    public static final List<String> COLONIZATION_SECTORS = List.of("scandal", "resistance", "failure", "success");

    public BuildingsDef {
        Objects.requireNonNull(urbanization, "urbanization");
        Objects.requireNonNull(buildings, "buildings");
        Objects.requireNonNull(constructionWheel, "constructionWheel");
        Objects.requireNonNull(colonization, "colonization");
        if (buildings.isEmpty()) {
            throw new ValidationException(ErrorCode.EMPTY_COLLECTION, ErrorDetails.of("field", "buildings.buildings"));
        }
        TreeSet<BuildingId> seen = new TreeSet<>();
        for (BuildingDef building : buildings) {
            Objects.requireNonNull(building, "buildings.buildings");
            if (!seen.add(building.id())) {
                throw new ValidationException(
                        ErrorCode.DUPLICATE_ID,
                        ErrorDetails.of("field", "buildings.buildings", "value", building.id()));
            }
        }
        buildings = List.copyOf(buildings);
    }

    /** Визначення будівлі за id. */
    public BuildingDef building(BuildingId id) {
        Objects.requireNonNull(id, "id");
        for (BuildingDef building : buildings) {
            if (building.id().equals(id)) {
                return building;
            }
        }
        throw new InvariantViolationException(ErrorDetails.of("check", "building_def", "value", id));
    }

    /** Чи є будівля з таким id. */
    public boolean contains(BuildingId id) {
        Objects.requireNonNull(id, "id");
        return buildings.stream().anyMatch(building -> building.id().equals(id));
    }

    /** Будівлі за id (детермінований порядок). */
    public SortedMap<BuildingId, BuildingDef> byId() {
        TreeMap<BuildingId, BuildingDef> map = new TreeMap<>();
        for (BuildingDef building : buildings) {
            map.put(building.id(), building);
        }
        return Collections.unmodifiableSortedMap(map);
    }

    /** Умова розміщення будівлі. */
    public enum Requirement {
        NONE,
        DEPOSIT,
        COAST;

        /** Ключ у контенті ({@code none}, {@code deposit}, {@code coast}). */
        public String key() {
            return name().toLowerCase(Locale.ROOT);
        }
    }

    /** Щорічні ефекти будівлі чи рівня урбанізації на показники держави. */
    public record Effects(int gdpGrowthBp, int science, int stability, int hdiHundredths) {

        public static final Effects ZERO = new Effects(0, 0, 0, 0);

        public Effects {
            Checks.inRange("buildings.effects.gdp_growth_bp", gdpGrowthBp, -500, 500);
            Checks.inRange("buildings.effects.science", science, -50, 50);
            Checks.inRange("buildings.effects.stability", stability, -20, 20);
            Checks.inRange("buildings.effects.hdi_hundredths", hdiHundredths, -20, 20);
        }
    }

    /** Вартість і тривалість розвитку міста на один рівень. */
    public record Develop(int costGdpBp, int years) {
        public Develop {
            Checks.inRange("buildings.urbanization.develop.cost_gdp_bp", costGdpBp, 1, Fixed.BP_SCALE);
            Checks.inRange("buildings.urbanization.develop.years", years, 1, 20);
        }
    }

    /**
     * Урбанізація провінцій (GD §5.3).
     *
     * @param thresholdsK пороги населення провінції в тисячах для рівнів 2..5 (строго зростають)
     * @param capitalMin мінімальний рівень урбанізації столиці
     * @param slotsPerLevel скільки слотів будівель дає кожен рівень урбанізації
     * @param develop вартість і тривалість розвитку з рівня 1→2, 2→3, 3→4, 4→5
     * @param effectsPerLevel ефекти за кожен рівень урбанізації понад перший
     */
    public record Urbanization(
            List<Integer> thresholdsK,
            int capitalMin,
            int slotsPerLevel,
            List<Develop> develop,
            Effects effectsPerLevel) {

        public Urbanization {
            Objects.requireNonNull(thresholdsK, "thresholdsK");
            Objects.requireNonNull(develop, "develop");
            Objects.requireNonNull(effectsPerLevel, "effectsPerLevel");
            if (thresholdsK.size() != DEVELOP_STEPS) {
                throw new ValidationException(
                        ErrorCode.VALUE_OUT_OF_RANGE,
                        ErrorDetails.of("field", "buildings.urbanization.thresholds_k", "value", thresholdsK.size()));
            }
            int previous = 0;
            for (Integer threshold : thresholdsK) {
                Objects.requireNonNull(threshold, "buildings.urbanization.thresholds_k");
                if (threshold <= previous) {
                    throw new ValidationException(
                            ErrorCode.OUT_OF_ORDER,
                            ErrorDetails.of("field", "buildings.urbanization.thresholds_k", "value", threshold));
                }
                previous = threshold;
            }
            Checks.inRange("buildings.urbanization.capital_min", capitalMin, 1, MAX_LEVEL);
            Checks.inRange("buildings.urbanization.slots_per_level", slotsPerLevel, 1, 10);
            if (develop.size() != DEVELOP_STEPS) {
                throw new ValidationException(
                        ErrorCode.VALUE_OUT_OF_RANGE,
                        ErrorDetails.of("field", "buildings.urbanization.develop", "value", develop.size()));
            }
            for (Develop step : develop) {
                Objects.requireNonNull(step, "buildings.urbanization.develop");
            }
            thresholdsK = List.copyOf(thresholdsK);
            develop = List.copyOf(develop);
        }

        /** Вартість і тривалість розвитку міста з рівня {@code level} на наступний (1..4). */
        public Develop developFrom(int level) {
            Checks.inRange("buildings.urbanization.level", level, 1, DEVELOP_STEPS);
            return develop.get(level - 1);
        }
    }

    /**
     * Будівля.
     *
     * @param ideologyCostBp множник вартості для ідеології в bp (10 000 — без змін); відсутня ідеологія — без змін
     */
    public record BuildingDef(
            BuildingId id,
            String category,
            int costGdpBp,
            int years,
            Requirement requires,
            SortedMap<IdeologyId, Integer> ideologyCostBp,
            Effects effects) {

        public BuildingDef {
            Objects.requireNonNull(id, "id");
            Checks.snakeCase("buildings.building.category", category);
            Checks.inRange("buildings.building.cost_gdp_bp", costGdpBp, 1, Fixed.BP_SCALE);
            Checks.inRange("buildings.building.years", years, 1, 20);
            Objects.requireNonNull(requires, "requires");
            Objects.requireNonNull(ideologyCostBp, "ideologyCostBp");
            Objects.requireNonNull(effects, "effects");
            TreeMap<IdeologyId, Integer> copy = new TreeMap<>();
            ideologyCostBp.forEach((ideology, bp) -> {
                Objects.requireNonNull(ideology, "buildings.building.ideology_cost_bp");
                Objects.requireNonNull(bp, "buildings.building.ideology_cost_bp");
                Checks.inRange("buildings.building.ideology_cost_bp", bp, 1, 20_000);
                copy.put(ideology, bp);
            });
            ideologyCostBp = Collections.unmodifiableSortedMap(copy);
        }

        /** Множник вартості для ідеології в bp (10 000, якщо ідеологія не змінює вартість). */
        public int ideologyBp(IdeologyId ideology) {
            return ideologyCostBp.getOrDefault(ideology, Fixed.BP_SCALE);
        }
    }

    /**
     * Сектор колеса будівництва чи колонізації.
     *
     * @param id ключ сектора ({@link #CONSTRUCTION_SECTORS} чи {@link #COLONIZATION_SECTORS})
     */
    public record Sector(String id, int weight, OutcomeTier tier, int quality) {
        public Sector {
            Checks.snakeCase("buildings.sector.id", id);
            Checks.inRange("buildings.sector.weight", weight, 1, Wheel.TOTAL_BP);
            Objects.requireNonNull(tier, "tier");
            Checks.inRange("buildings.sector.quality", quality, 0, 100);
        }
    }

    /** Перевірка секторів: рівно очікувані id у цьому порядку (від найгіршого), tier не спадає. */
    private static List<Sector> checkSectors(String field, List<Sector> sectors, List<String> expected) {
        Objects.requireNonNull(sectors, field);
        if (sectors.isEmpty()) {
            throw new ValidationException(ErrorCode.EMPTY_COLLECTION, ErrorDetails.of("field", field));
        }
        TreeSet<String> seen = new TreeSet<>();
        OutcomeTier previous = null;
        for (Sector sector : sectors) {
            Objects.requireNonNull(sector, field);
            if (!seen.add(sector.id())) {
                throw new ValidationException(
                        ErrorCode.DUPLICATE_ID, ErrorDetails.of("field", field, "value", sector.id()));
            }
            if (previous != null && sector.tier().ordinal() < previous.ordinal()) {
                throw new ValidationException(
                        ErrorCode.OUT_OF_ORDER, ErrorDetails.of("field", field + ".tier", "value", sector.id()));
            }
            previous = sector.tier();
        }
        for (String id : expected) {
            if (!seen.contains(id)) {
                throw new ValidationException(
                        ErrorCode.MISSING_DEFINITION, ErrorDetails.of("field", field, "value", id));
            }
        }
        for (int i = 0; i < sectors.size(); i++) {
            if (i >= expected.size() || !sectors.get(i).id().equals(expected.get(i))) {
                throw new ValidationException(
                        ErrorCode.OUT_OF_ORDER,
                        ErrorDetails.of("field", field, "value", sectors.get(i).id()));
            }
        }
        return List.copyOf(sectors);
    }

    /** Знаходить сектор за ключем. */
    private static Sector find(List<Sector> sectors, String id) {
        for (Sector sector : sectors) {
            if (sector.id().equals(id)) {
                return sector;
            }
        }
        throw new InvariantViolationException(ErrorDetails.of("check", "building_sector", "value", id));
    }

    /**
     * Перевага колеса будівництва.
     *
     * @param stabilityNeutral стабільність без впливу на перевагу
     * @param stabilityPer10 перевага за кожні 10 стабільності понад нейтральну
     * @param urbanizationPerLevel перевага за кожен рівень урбанізації понад перший
     * @param infrastructureBaselineBp частка бюджету на інфраструктуру без впливу
     * @param infrastructurePer1000 перевага за кожні 1000 bp інфраструктури понад базу
     */
    public record ConstructionAdvantage(
            int stabilityNeutral,
            int stabilityPer10,
            int urbanizationPerLevel,
            int infrastructureBaselineBp,
            int infrastructurePer1000) {
        public ConstructionAdvantage {
            Checks.inRange("buildings.construction_wheel.advantage.stability_neutral", stabilityNeutral, 0, 100);
            Checks.inRange("buildings.construction_wheel.advantage.stability_per_10", stabilityPer10, 0, 30);
            Checks.inRange(
                    "buildings.construction_wheel.advantage.urbanization_per_level", urbanizationPerLevel, 0, 30);
            Checks.inRange(
                    "buildings.construction_wheel.advantage.infrastructure_baseline_bp",
                    infrastructureBaselineBp,
                    0,
                    Fixed.BP_SCALE);
            Checks.inRange(
                    "buildings.construction_wheel.advantage.infrastructure_per_1000", infrastructurePer1000, 0, 100);
        }
    }

    /**
     * Колесо будівництва проєкту, що завершується.
     *
     * @param overrunBp додаткова вартість при перевитраті, bp від вартості проєкту
     */
    public record ConstructionWheelDef(List<Sector> sectors, int overrunBp, ConstructionAdvantage advantage) {
        public ConstructionWheelDef {
            sectors = checkSectors("buildings.construction_wheel.sectors", sectors, CONSTRUCTION_SECTORS);
            Checks.inRange("buildings.construction_wheel.overrun_bp", overrunBp, 1, Fixed.BP_SCALE);
            Objects.requireNonNull(advantage, "advantage");
        }

        /** Сектор за ключем. */
        public Sector sector(String id) {
            return find(sectors, id);
        }
    }

    /** Перевага колеса колонізації. */
    public record ColonizationAdvantage(int stabilityNeutral, int stabilityPer10) {
        public ColonizationAdvantage {
            Checks.inRange("buildings.colonization.advantage.stability_neutral", stabilityNeutral, 0, 100);
            Checks.inRange("buildings.colonization.advantage.stability_per_10", stabilityPer10, 0, 30);
        }
    }

    /**
     * Колонізація вільних провінцій.
     *
     * @param costGdpBp вартість у bp ВВП
     * @param minStability мінімальна ефективна стабільність для наказу
     * @param resistanceStability штраф стабільності при опорі (додатне число — величина штрафу)
     * @param scandalInfluence штраф впливу при скандалі (величина)
     * @param scandalLegitimacy штраф легітимності при скандалі (величина)
     */
    public record ColonizationDef(
            int costGdpBp,
            int minStability,
            List<Sector> sectors,
            int resistanceStability,
            int scandalInfluence,
            int scandalLegitimacy,
            ColonizationAdvantage advantage) {
        public ColonizationDef {
            Checks.inRange("buildings.colonization.cost_gdp_bp", costGdpBp, 1, Fixed.BP_SCALE);
            Checks.inRange("buildings.colonization.min_stability", minStability, 0, 100);
            sectors = checkSectors("buildings.colonization.sectors", sectors, COLONIZATION_SECTORS);
            Checks.inRange("buildings.colonization.resistance_stability", resistanceStability, 0, 100);
            Checks.inRange("buildings.colonization.scandal_influence", scandalInfluence, 0, 100);
            Checks.inRange("buildings.colonization.scandal_legitimacy", scandalLegitimacy, 0, 100);
            Objects.requireNonNull(advantage, "advantage");
        }

        /** Сектор за ключем. */
        public Sector sector(String id) {
            return find(sectors, id);
        }
    }
}
