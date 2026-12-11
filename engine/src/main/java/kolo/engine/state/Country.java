package kolo.engine.state;

import java.util.ArrayList;
import java.util.Collections;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.SortedMap;
import java.util.SortedSet;
import java.util.TreeMap;
import java.util.TreeSet;
import kolo.engine.content.IdeologyId;
import kolo.engine.content.NameStyleId;
import kolo.engine.content.SubIdeologyId;
import kolo.engine.error.Checks;
import kolo.engine.modifier.Modifier;
import kolo.engine.util.Fixed;
import kolo.engine.wheel.RollRecord;

/**
 * Держава (GD §4, §5.1, §7): географічна столиця, лад, релігія, економіка, показники, модифікатори, мітки, прапорці й
 * відомі люди.
 *
 * <p>Базові значення зберігаються без модифікаторів: ефективні рахує {@link kolo.engine.modifier.Modifiers}.
 */
public final class Country {

    private final CountryId id;
    private ControlType control;
    private LocalizedName name;
    private final NameStyleId nameStyle;
    private ProvinceId capital;
    private IdeologyId ideology;
    private SubIdeologyId subIdeology;
    private ReligionId religion;
    private final EnumMap<TechBranch, Integer> startDevelopment;
    private int gdpPerCapita;
    private long gdp;
    private int stability;
    private int hdi;
    private int hdiProgress;
    private int influence;
    private int legitimacy;
    private int warWeariness;
    private int science;
    private long treasury;
    private BudgetAllocation budget;
    private int taxRateBp;
    private EconomicTrend economicTrend;
    private int economicTrendSinceTurn;
    private int armyShareBp;
    private int training;
    private NuclearStatus nuclear;
    private int warheads;
    private int fateTokens;
    private final List<Modifier> modifiers;
    private final TreeSet<String> tags;
    private final TreeMap<String, Integer> flags;
    private final TreeMap<String, Long> counters;
    private final List<PersonId> people;
    private final CountryOrigin origin;
    private final List<RollRecord> generationRolls;

    /**
     * @param nameStyle мовний стиль назви — ним звуть людей держави
     * @param religion державна релігія; {@code null} — світська держава
     * @param startDevelopment розвиненість галузей на 1970 рік, кожна галузь ({@link Development})
     * @param gdpPerCapita ВВП на душу, умовні долари 1970 року
     * @param hdi ІЛР ({@link Stat#HDI})
     * @param armyShareBp частка населення під зброєю, bp
     * @param training рівень вишколу армії ({@link Training})
     * @param warheads боєголовки; лише в арсеналу
     * @param fateTokens жетони долі {@code 0..}{@value FateTokens#MAX}
     * @param modifiers модифікатори в порядку набуття
     * @param people відомі люди в порядку появи
     * @param generationRolls записи коліс генерації в порядку кидків
     */
    public Country(
            CountryId id,
            ControlType control,
            LocalizedName name,
            NameStyleId nameStyle,
            ProvinceId capital,
            IdeologyId ideology,
            SubIdeologyId subIdeology,
            ReligionId religion,
            Map<TechBranch, Integer> startDevelopment,
            int gdpPerCapita,
            int hdi,
            int armyShareBp,
            int training,
            NuclearStatus nuclear,
            int warheads,
            int fateTokens,
            List<Modifier> modifiers,
            SortedSet<String> tags,
            List<PersonId> people,
            CountryOrigin origin,
            List<RollRecord> generationRolls) {
        this(
                id,
                control,
                name,
                nameStyle,
                capital,
                ideology,
                subIdeology,
                religion,
                startDevelopment,
                gdpPerCapita,
                hdi,
                armyShareBp,
                training,
                nuclear,
                warheads,
                fateTokens,
                modifiers,
                tags,
                new TreeMap<>(),
                new TreeMap<>(),
                people,
                origin,
                generationRolls);
    }

    public Country(
            CountryId id,
            ControlType control,
            LocalizedName name,
            NameStyleId nameStyle,
            ProvinceId capital,
            IdeologyId ideology,
            SubIdeologyId subIdeology,
            ReligionId religion,
            Map<TechBranch, Integer> startDevelopment,
            int gdpPerCapita,
            int hdi,
            int armyShareBp,
            int training,
            NuclearStatus nuclear,
            int warheads,
            int fateTokens,
            List<Modifier> modifiers,
            SortedSet<String> tags,
            Map<String, Integer> flags,
            Map<String, Long> counters,
            List<PersonId> people,
            CountryOrigin origin,
            List<RollRecord> generationRolls) {
        this(
                id,
                control,
                name,
                nameStyle,
                capital,
                ideology,
                subIdeology,
                religion,
                startDevelopment,
                gdpPerCapita,
                hdi,
                armyShareBp,
                training,
                nuclear,
                warheads,
                fateTokens,
                modifiers,
                tags,
                flags,
                counters,
                people,
                origin,
                generationRolls,
                CountryEconomy.EMPTY);
    }

    public Country(
            CountryId id,
            ControlType control,
            LocalizedName name,
            NameStyleId nameStyle,
            ProvinceId capital,
            IdeologyId ideology,
            SubIdeologyId subIdeology,
            ReligionId religion,
            Map<TechBranch, Integer> startDevelopment,
            int gdpPerCapita,
            int hdi,
            int armyShareBp,
            int training,
            NuclearStatus nuclear,
            int warheads,
            int fateTokens,
            List<Modifier> modifiers,
            SortedSet<String> tags,
            Map<String, Integer> flags,
            Map<String, Long> counters,
            List<PersonId> people,
            CountryOrigin origin,
            List<RollRecord> generationRolls,
            CountryEconomy economy) {
        this.id = Objects.requireNonNull(id, "id");
        this.control = Objects.requireNonNull(control, "control");
        this.name = Objects.requireNonNull(name, "name");
        this.nameStyle = Objects.requireNonNull(nameStyle, "nameStyle");
        this.capital = Objects.requireNonNull(capital, "capital");
        this.ideology = Objects.requireNonNull(ideology, "ideology");
        this.subIdeology = Objects.requireNonNull(subIdeology, "subIdeology");
        this.religion = religion;
        this.startDevelopment = new EnumMap<>(TechBranch.class);
        this.startDevelopment.putAll(startDevelopment);
        this.gdpPerCapita = Checks.inRange("gdp_per_capita", gdpPerCapita, 0, Integer.MAX_VALUE);
        Objects.requireNonNull(economy, "economy");
        this.gdp = economy.gdp();
        this.stability = economy.stability();
        this.hdi = hdi;
        this.hdiProgress = economy.hdiProgress();
        this.influence = economy.influence();
        this.legitimacy = economy.legitimacy();
        this.warWeariness = economy.warWeariness();
        this.science = economy.science();
        this.treasury = economy.treasury();
        this.budget = economy.budget();
        this.taxRateBp = economy.taxRateBp();
        this.economicTrend = economy.economicTrend();
        this.economicTrendSinceTurn = economy.economicTrendSinceTurn();
        this.armyShareBp = armyShareBp;
        this.training = training;
        this.nuclear = Objects.requireNonNull(nuclear, "nuclear");
        this.warheads = warheads;
        this.fateTokens = fateTokens;
        this.modifiers = new ArrayList<>(modifiers);
        this.tags = new TreeSet<>(tags);
        this.flags = new TreeMap<>(flags);
        this.counters = new TreeMap<>(counters);
        this.people = new ArrayList<>(people);
        this.origin = Objects.requireNonNull(origin, "origin");
        this.generationRolls = List.copyOf(generationRolls);
    }

    /** Глибока копія: чернетка ходу змінює її, не чіпаючи оригінал. Записи й модифікатори — незмінні значення. */
    public Country copy() {
        return new Country(
                id,
                control,
                name,
                nameStyle,
                capital,
                ideology,
                subIdeology,
                religion,
                startDevelopment,
                gdpPerCapita,
                hdi,
                armyShareBp,
                training,
                nuclear,
                warheads,
                fateTokens,
                modifiers,
                tags,
                flags,
                counters,
                people,
                origin,
                generationRolls,
                economy());
    }

    public CountryId id() {
        return id;
    }

    public ControlType control() {
        return control;
    }

    public void setControl(ControlType control) {
        this.control = Objects.requireNonNull(control, "control");
    }

    public LocalizedName name() {
        return name;
    }

    public void setName(LocalizedName name) {
        this.name = Objects.requireNonNull(name, "name");
    }

    /** Мовний стиль назви: ним звуть людей держави. */
    public NameStyleId nameStyle() {
        return nameStyle;
    }

    public ProvinceId capital() {
        return capital;
    }

    public void setCapital(ProvinceId capital) {
        this.capital = Objects.requireNonNull(capital, "capital");
    }

    public IdeologyId ideology() {
        return ideology;
    }

    public SubIdeologyId subIdeology() {
        return subIdeology;
    }

    /** Змінює лад: ідеологію й підкласифікацію разом. */
    public void setRegime(IdeologyId ideology, SubIdeologyId subIdeology) {
        this.ideology = Objects.requireNonNull(ideology, "ideology");
        this.subIdeology = Objects.requireNonNull(subIdeology, "subIdeology");
    }

    /** Державна релігія; порожньо — світська держава. */
    public Optional<ReligionId> religion() {
        return Optional.ofNullable(religion);
    }

    public void setReligion(ReligionId religion) {
        this.religion = religion;
    }

    /** Розвиненість галузей на 1970 рік (GD §4.3); не змінюється — далі розвиток дають технології. */
    public Map<TechBranch, Integer> startDevelopment() {
        return Collections.unmodifiableMap(startDevelopment);
    }

    /** ВВП на душу, умовні долари 1970 року. */
    public int gdpPerCapita() {
        return gdpPerCapita;
    }

    public void setGdpPerCapita(int gdpPerCapita) {
        this.gdpPerCapita = Checks.inRange("gdp_per_capita", gdpPerCapita, 0, Integer.MAX_VALUE);
    }

    /** ІЛР без модифікаторів. */
    public int hdi() {
        return hdi;
    }

    public void setHdi(int hdi) {
        this.hdi = hdi;
    }

    /** Загальний ВВП, млн умовних доларів 1970 року. */
    public long gdp() {
        return gdp;
    }

    public void setGdp(long gdp) {
        this.gdp = Checks.inRange("gdp", gdp, Stat.GDP.min(), Stat.GDP.max());
    }

    /** Базова стабільність ({@code 0..100}). */
    public int stability() {
        return stability;
    }

    public void setStability(int stability) {
        this.stability = Checks.inRange("stability", stability, (int) Stat.STABILITY.min(), (int) Stat.STABILITY.max());
    }

    /** Накопичені соті частки ІЛР ({@code -99..99}). */
    public int hdiProgress() {
        return hdiProgress;
    }

    public void setHdiProgress(int hdiProgress) {
        this.hdiProgress = Checks.inRange(
                "hdi_progress", hdiProgress, -CountryEconomy.HDI_PROGRESS_MAX, CountryEconomy.HDI_PROGRESS_MAX);
    }

    /** Базовий вплив ({@code 0..100}). */
    public int influence() {
        return influence;
    }

    public void setInfluence(int influence) {
        this.influence = Checks.inRange("influence", influence, (int) Stat.INFLUENCE.min(), (int) Stat.INFLUENCE.max());
    }

    /** Базова легітимність ({@code 0..100}). */
    public int legitimacy() {
        return legitimacy;
    }

    public void setLegitimacy(int legitimacy) {
        this.legitimacy =
                Checks.inRange("legitimacy", legitimacy, (int) Stat.LEGITIMACY.min(), (int) Stat.LEGITIMACY.max());
    }

    /** Базова втома від війни ({@code 0..100}). */
    public int warWeariness() {
        return warWeariness;
    }

    public void setWarWeariness(int warWeariness) {
        this.warWeariness = Checks.inRange(
                "war_weariness", warWeariness, (int) Stat.WAR_WEARINESS.min(), (int) Stat.WAR_WEARINESS.max());
    }

    /** Базовий науковий потенціал, очок/рік. */
    public int science() {
        return science;
    }

    public void setScience(int science) {
        this.science = Checks.inRange("science", science, (int) Stat.SCIENCE.min(), (int) Stat.SCIENCE.max());
    }

    /** Базові показники держави без модифікаторів. */
    public CountryStats baseStats() {
        return new CountryStats(gdp, stability, hdi, influence, legitimacy, warWeariness, science);
    }

    /** Змінює базовий показник держави на {@code delta} з обрізанням до меж показника. */
    public void addStat(Stat stat, long delta) {
        Objects.requireNonNull(stat, "stat");
        long current = stat.of(baseStats());
        long next;
        if (delta > 0 && current > Long.MAX_VALUE - delta) {
            next = stat.max();
        } else if (delta < 0 && current < Long.MIN_VALUE - delta) {
            next = stat.min();
        } else {
            next = stat.clamp(current + delta);
        }
        switch (stat) {
            case GDP -> this.gdp = next;
            case STABILITY -> this.stability = (int) next;
            case HDI -> this.hdi = (int) next;
            case INFLUENCE -> this.influence = (int) next;
            case LEGITIMACY -> this.legitimacy = (int) next;
            case WAR_WEARINESS -> this.warWeariness = (int) next;
            case SCIENCE -> this.science = (int) next;
        }
    }

    /** Скарбниця, млн умовних доларів 1970 року. */
    public long treasury() {
        return treasury;
    }

    public void setTreasury(long treasury) {
        this.treasury = Checks.inRange("treasury", treasury, 0, Long.MAX_VALUE);
    }

    /** Розподіл бюджету в bp (сума 10 000). */
    public BudgetAllocation budget() {
        return budget;
    }

    public void setBudget(BudgetAllocation budget) {
        this.budget = Objects.requireNonNull(budget, "budget");
    }

    /** Податкова ставка в bp ({@code 0..10_000}). */
    public int taxRateBp() {
        return taxRateBp;
    }

    public void setTaxRateBp(int taxRateBp) {
        this.taxRateBp = Checks.inRange("tax_rate_bp", taxRateBp, 0, Fixed.BP_SCALE);
    }

    /** Поточний тренд 5-річного колеса економічного циклу. */
    public EconomicTrend economicTrend() {
        return economicTrend;
    }

    /** Хід встановлення поточного економічного тренду. */
    public int economicTrendSinceTurn() {
        return economicTrendSinceTurn;
    }

    /** Оновлює тренд економічного циклу разом із ходом його встановлення. */
    public void setEconomicTrend(EconomicTrend trend, int sinceTurn) {
        this.economicTrend = Objects.requireNonNull(trend, "trend");
        this.economicTrendSinceTurn = Checks.inRange("economic_trend_since_turn", sinceTurn, 0, Integer.MAX_VALUE);
    }

    /** Знімок економічного стану держави. */
    public CountryEconomy economy() {
        return new CountryEconomy(
                gdp,
                stability,
                hdiProgress,
                influence,
                legitimacy,
                warWeariness,
                science,
                treasury,
                budget,
                taxRateBp,
                economicTrend,
                economicTrendSinceTurn);
    }

    /** Частка населення під зброєю, bp. */
    public int armyShareBp() {
        return armyShareBp;
    }

    public void setArmyShareBp(int armyShareBp) {
        this.armyShareBp = armyShareBp;
    }

    /** Рівень вишколу армії. */
    public int training() {
        return training;
    }

    public void setTraining(int training) {
        this.training = training;
    }

    public NuclearStatus nuclear() {
        return nuclear;
    }

    public int warheads() {
        return warheads;
    }

    /** Змінює ядерний статус разом із кількістю боєголовок. */
    public void setNuclear(NuclearStatus nuclear, int warheads) {
        this.nuclear = Objects.requireNonNull(nuclear, "nuclear");
        this.warheads = warheads;
    }

    public int fateTokens() {
        return fateTokens;
    }

    public void setFateTokens(int fateTokens) {
        this.fateTokens = fateTokens;
    }

    /** Модифікатори в порядку набуття; змінний список стану. */
    public List<Modifier> modifiers() {
        return modifiers;
    }

    /** Мітки держави; змінний набір стану. */
    public SortedSet<String> tags() {
        return tags;
    }

    /** Прапорці держави (ключ → хід встановлення); змінна мапа стану. */
    public SortedMap<String, Integer> flags() {
        return flags;
    }

    /** Лічильники держави; змінна мапа стану. */
    public SortedMap<String, Long> counters() {
        return counters;
    }

    /** Відомі люди в порядку появи; змінний список стану. */
    public List<PersonId> people() {
        return people;
    }

    public CountryOrigin origin() {
        return origin;
    }

    /** Записи коліс генерації в порядку кидків. */
    public List<RollRecord> generationRolls() {
        return generationRolls;
    }

    @Override
    public boolean equals(Object other) {
        return other instanceof Country that
                && id.equals(that.id)
                && control == that.control
                && name.equals(that.name)
                && nameStyle.equals(that.nameStyle)
                && capital.equals(that.capital)
                && ideology.equals(that.ideology)
                && subIdeology.equals(that.subIdeology)
                && Objects.equals(religion, that.religion)
                && startDevelopment.equals(that.startDevelopment)
                && gdpPerCapita == that.gdpPerCapita
                && gdp == that.gdp
                && stability == that.stability
                && hdi == that.hdi
                && hdiProgress == that.hdiProgress
                && influence == that.influence
                && legitimacy == that.legitimacy
                && warWeariness == that.warWeariness
                && science == that.science
                && treasury == that.treasury
                && budget.equals(that.budget)
                && taxRateBp == that.taxRateBp
                && economicTrend == that.economicTrend
                && economicTrendSinceTurn == that.economicTrendSinceTurn
                && armyShareBp == that.armyShareBp
                && training == that.training
                && nuclear == that.nuclear
                && warheads == that.warheads
                && fateTokens == that.fateTokens
                && modifiers.equals(that.modifiers)
                && tags.equals(that.tags)
                && flags.equals(that.flags)
                && counters.equals(that.counters)
                && people.equals(that.people)
                && origin.equals(that.origin)
                && generationRolls.equals(that.generationRolls);
    }

    @Override
    public int hashCode() {
        return Objects.hash(id, name, capital, ideology, subIdeology, religion, gdpPerCapita, hdi, tags, people);
    }

    @Override
    public String toString() {
        return "Country[" + id + ", " + name.shortName().nominative() + "]";
    }
}
