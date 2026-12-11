package kolo.engine.content;

import java.util.Collections;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.SortedMap;
import java.util.TreeMap;
import java.util.TreeSet;
import kolo.engine.content.event.EventContent;
import kolo.engine.error.Checks;
import kolo.engine.error.ErrorCode;
import kolo.engine.error.ErrorDetails;
import kolo.engine.error.ValidationException;
import kolo.engine.state.Development;
import kolo.engine.state.NuclearStatus;
import kolo.engine.state.PersonKind;
import kolo.engine.state.TechBranch;
import kolo.engine.state.Training;
import kolo.engine.state.WorldLimits;

/**
 * Увесь контент гри: незмінний, зібраний і перевірений при старті.
 *
 * <p>Світ фіксує {@link #hash()} при створенні; клієнт і сервер звіряють його при підключенні. Колекції —
 * впорядковані за id, тож ітерація детермінована.
 */
public final class ContentPack {

    private final String hash;
    private final SortedMap<IdeologyId, IdeologyDef> ideologies;
    private final List<IdeologyDef> ideologiesInContentOrder;
    private final SortedMap<SubIdeologyId, IdeologyId> subIdeologyOwners;
    private final SortedMap<DoctrineId, DoctrineDef> doctrines;
    private final SortedMap<ResourceId, ResourceDef> resources;
    private final SortedMap<TechBranch, TechBranchDef> techBranches;
    private final SortedMap<Integer, DevelopmentLevelDef> developmentLevels;
    private final SortedMap<NuclearStatus, NuclearStatusDef> nuclearStatuses;
    private final List<GdpLevelDef> gdpLevels;
    private final SortedMap<GdpLevelId, GdpLevelDef> gdpLevelsById;
    private final List<HdiLevelDef> hdiLevels;
    private final SortedMap<HdiLevelId, HdiLevelDef> hdiLevelsById;
    private final List<ArmySizeDef> armySizes;
    private final SortedMap<ArmySizeId, ArmySizeDef> armySizesById;
    private final SortedMap<Integer, TrainingLevelDef> trainingLevels;
    private final SortedMap<PersonKind, PersonKindDef> personKinds;
    private final SortedMap<TraitId, TraitDef> traits;
    private final NameContent names;
    private final BackstoryContent backstory;
    private final StreakContent streaks;
    private final ReligionContent religions;
    private final MapContent map;
    private final BalanceDef balance;
    private final EconomyDef economy;
    private final BuildingsDef buildings;
    private final EventContent events;

    /** Конструктор без подій ({@link EventContent#EMPTY}) — зручно для фікстур генерації. */
    public ContentPack(
            String hash,
            List<IdeologyDef> ideologies,
            List<DoctrineDef> doctrines,
            List<ResourceDef> resources,
            List<TechBranchDef> techBranches,
            List<DevelopmentLevelDef> developmentLevels,
            List<NuclearStatusDef> nuclearStatuses,
            List<GdpLevelDef> gdpLevels,
            List<HdiLevelDef> hdiLevels,
            List<ArmySizeDef> armySizes,
            List<TrainingLevelDef> trainingLevels,
            List<PersonKindDef> personKinds,
            List<TraitDef> traits,
            NameContent names,
            BackstoryContent backstory,
            StreakContent streaks,
            ReligionContent religions,
            MapContent map,
            BalanceDef balance,
            EconomyDef economy,
            BuildingsDef buildings) {
        this(
                hash,
                ideologies,
                doctrines,
                resources,
                techBranches,
                developmentLevels,
                nuclearStatuses,
                gdpLevels,
                hdiLevels,
                armySizes,
                trainingLevels,
                personKinds,
                traits,
                names,
                backstory,
                streaks,
                religions,
                map,
                balance,
                economy,
                buildings,
                EventContent.EMPTY);
    }

    /**
     * @param hash хеш вихідних файлів контенту
     * @param ideologies ідеології в порядку контенту (порядок секторів колеса ідеології)
     * @param techBranches рівно по одному визначенню на кожну {@link TechBranch}
     * @param developmentLevels рівно по одному визначенню на кожен рівень {@link Development#MIN}..{@link
     *     Development#MAX}
     * @param nuclearStatuses рівно по одному визначенню на кожен {@link NuclearStatus}
     * @param gdpLevels рівні ВВП на душу від найбіднішого до найбагатшого (порядок секторів колеса ВВП)
     * @param hdiLevels рівні ІЛР від найнижчого до найвищого (порядок секторів колеса ІЛР)
     * @param armySizes рівні розміру армії від найменшої до найбільшої (порядок секторів колеса розміру армії)
     * @param trainingLevels рівно по одному визначенню на кожен рівень вишколу {@link Training#MIN}..{@link
     *     Training#MAX}, від ополчення до еліти (порядок секторів колеса вишколу)
     * @param personKinds рівно по одному визначенню на кожен {@link PersonKind}; мітки в добавках до ваги мають
     *     джерело, як і мітки фрагментів передісторії
     * @param traits риси постатей; кожному типу постаті доступна хоча б одна
     * @param names назви держав; кожній підкласифікації доступна хоча б одна форма державності
     * @param backstory фрагменти передісторії; кожна мітка в їхніх умовах і вагах має джерело: ідеологію,
     *     підкласифікацію, рівень розвиненості, ядерний статус, рівень ВВП, ІЛР, розміру армії чи вишколу, фрагмент,
     *     колесо стріку чи його нагороду, частину релігії, світську державу або словник міток коліс генерації
     * @param streaks колеса стріків генерації
     * @param religions шаблон релігій світу: архетипи, аспекти, догмати, устрої, форми назви віри, колесо релігії
     *     держави; мітки релігій — джерело міток передісторії й типів постатей
     * @param map контент карти: шаблони, сітка, материки; найменший світ балансу вміщує мінімум провінцій кожного
     *     материка будь-якого шаблону, а сітка найбільшого — не більше {@link MapGridDef#MAX_CELLS} комірок
     * @param buildings урбанізація, будівлі (ідеології їхньої вартості відомі), колеса будівництва й колонізації
     * @param events події, колеса наслідків і шаблони держав ({@code events/**}, {@code templates/countries/**})
     * @throws ValidationException якщо якась колекція порожня, id повторюється (зокрема id підкласифікацій різних
     *     ідеологій), бракує визначення галузі, рівня, статусу чи типу постаті, рівні ВВП, ІЛР, розміру армії
     *     чи вишколу не впорядковано від нижчого до вищого ({@link ErrorCode#OUT_OF_ORDER}), риса посилається на невідому рису,
     *     типу постаті не доступна жодна риса, форма державності посилається на невідому ідеологію чи
     *     підкласифікацію, підкласифікації не доступна жодна форма, фрагмент передісторії чи вага типу постаті
     *     залежить від мітки без джерела, світська держава залежить від мітки, якої немає в ладу, межі кількості
     *     провінцій балансу не узгоджені з шаблонами карти ({@link ErrorCode#VALUE_OUT_OF_RANGE}) або подія посилається
     *     на невідому ідеологію, підкласифікацію, аспект, догмат, форму державності чи мітку без джерела
     */
    public ContentPack(
            String hash,
            List<IdeologyDef> ideologies,
            List<DoctrineDef> doctrines,
            List<ResourceDef> resources,
            List<TechBranchDef> techBranches,
            List<DevelopmentLevelDef> developmentLevels,
            List<NuclearStatusDef> nuclearStatuses,
            List<GdpLevelDef> gdpLevels,
            List<HdiLevelDef> hdiLevels,
            List<ArmySizeDef> armySizes,
            List<TrainingLevelDef> trainingLevels,
            List<PersonKindDef> personKinds,
            List<TraitDef> traits,
            NameContent names,
            BackstoryContent backstory,
            StreakContent streaks,
            ReligionContent religions,
            MapContent map,
            BalanceDef balance,
            EconomyDef economy,
            BuildingsDef buildings,
            EventContent events) {
        this.hash = Checks.notBlank("content.hash", hash);

        TreeMap<IdeologyId, IdeologyDef> ideologyMap = new TreeMap<>();
        TreeMap<SubIdeologyId, IdeologyId> owners = new TreeMap<>();
        for (IdeologyDef ideology : nonEmpty("ideologies", ideologies)) {
            put("ideology.id", ideologyMap, ideology.id(), ideology);
            for (SubIdeologyDef sub : ideology.subIdeologies()) {
                put("sub_ideology.id", owners, sub.id(), ideology.id());
            }
        }
        this.ideologies = Collections.unmodifiableSortedMap(ideologyMap);
        this.ideologiesInContentOrder = List.copyOf(ideologies);
        this.subIdeologyOwners = Collections.unmodifiableSortedMap(owners);

        TreeMap<DoctrineId, DoctrineDef> doctrineMap = new TreeMap<>();
        for (DoctrineDef doctrine : nonEmpty("doctrines", doctrines)) {
            put("doctrine.id", doctrineMap, doctrine.id(), doctrine);
        }
        this.doctrines = Collections.unmodifiableSortedMap(doctrineMap);

        TreeMap<ResourceId, ResourceDef> resourceMap = new TreeMap<>();
        for (ResourceDef resource : nonEmpty("resources", resources)) {
            put("resource.id", resourceMap, resource.id(), resource);
        }
        this.resources = Collections.unmodifiableSortedMap(resourceMap);

        TreeMap<TechBranch, TechBranchDef> branchMap = new TreeMap<>();
        for (TechBranchDef branch : techBranches) {
            put("tech_branch.id", branchMap, branch.branch(), branch.branch().key(), branch);
        }
        this.techBranches = Defs.complete("tech_branches", branchMap, List.of(TechBranch.values()), TechBranch::key);

        TreeMap<Integer, DevelopmentLevelDef> levelMap = new TreeMap<>();
        for (DevelopmentLevelDef level : developmentLevels) {
            put("development_level.level", levelMap, level.level(), level.level(), level);
        }
        this.developmentLevels = Defs.complete("development_levels", levelMap, Development.levels(), level -> level);

        TreeMap<NuclearStatus, NuclearStatusDef> nuclearMap = new TreeMap<>();
        for (NuclearStatusDef status : nuclearStatuses) {
            put(
                    "nuclear_status.id",
                    nuclearMap,
                    status.status(),
                    status.status().key(),
                    status);
        }
        this.nuclearStatuses =
                Defs.complete("nuclear_statuses", nuclearMap, List.of(NuclearStatus.values()), NuclearStatus::key);

        TreeMap<GdpLevelId, GdpLevelDef> gdpMap = new TreeMap<>();
        GdpLevelDef previousGdp = null;
        for (GdpLevelDef gdp : nonEmpty("gdp_levels", gdpLevels)) {
            put("gdp_level.id", gdpMap, gdp.id(), gdp);
            if (previousGdp != null) {
                GdpLevelDef.checkFollows(previousGdp, gdp);
            }
            previousGdp = gdp;
        }
        this.gdpLevels = List.copyOf(gdpLevels);
        this.gdpLevelsById = Collections.unmodifiableSortedMap(gdpMap);

        TreeMap<HdiLevelId, HdiLevelDef> hdiMap = new TreeMap<>();
        HdiLevelDef previousHdi = null;
        for (HdiLevelDef hdi : nonEmpty("hdi_levels", hdiLevels)) {
            put("hdi_level.id", hdiMap, hdi.id(), hdi);
            if (previousHdi != null) {
                HdiLevelDef.checkFollows(previousHdi, hdi);
            }
            previousHdi = hdi;
        }
        this.hdiLevels = List.copyOf(hdiLevels);
        this.hdiLevelsById = Collections.unmodifiableSortedMap(hdiMap);

        TreeMap<ArmySizeId, ArmySizeDef> armyMap = new TreeMap<>();
        ArmySizeDef previousArmy = null;
        for (ArmySizeDef army : nonEmpty("army_sizes", armySizes)) {
            put("army_size.id", armyMap, army.id(), army);
            if (previousArmy != null) {
                ArmySizeDef.checkFollows(previousArmy, army);
            }
            previousArmy = army;
        }
        this.armySizes = List.copyOf(armySizes);
        this.armySizesById = Collections.unmodifiableSortedMap(armyMap);

        TreeMap<Integer, TrainingLevelDef> trainingMap = new TreeMap<>();
        TrainingLevelDef previousTraining = null;
        for (TrainingLevelDef training : trainingLevels) {
            put("training_level.level", trainingMap, training.level(), training.level(), training);
            if (previousTraining != null) {
                TrainingLevelDef.checkFollows(previousTraining, training);
            }
            previousTraining = training;
        }
        this.trainingLevels = Defs.complete("training_levels", trainingMap, Training.levels(), level -> level);

        TreeMap<PersonKind, PersonKindDef> kindMap = new TreeMap<>();
        for (PersonKindDef kind : personKinds) {
            put("person_kind.id", kindMap, kind.kind(), kind.kind().key(), kind);
        }
        this.personKinds = Defs.complete("person_kinds", kindMap, List.of(PersonKind.values()), PersonKind::key);

        TreeMap<TraitId, TraitDef> traitMap = new TreeMap<>();
        for (TraitDef trait : nonEmpty("traits", traits)) {
            put("trait.id", traitMap, trait.id(), trait);
        }
        for (TraitDef trait : traitMap.values()) {
            for (TraitId other : trait.incompatible()) {
                if (!traitMap.containsKey(other)) {
                    throw new ValidationException(
                            ErrorCode.UNKNOWN_REFERENCE,
                            ErrorDetails.of("field", "trait." + trait.id() + ".incompatible", "value", other));
                }
            }
        }
        // Інакше генератор не зможе дати постаті цього типу жодної риси.
        for (PersonKind kind : PersonKind.values()) {
            if (traitMap.values().stream().noneMatch(trait -> trait.allows(kind))) {
                throw new ValidationException(
                        ErrorCode.MISSING_DEFINITION, ErrorDetails.of("field", "traits", "value", kind.key()));
            }
        }
        this.traits = Collections.unmodifiableSortedMap(traitMap);

        this.names = Objects.requireNonNull(names, "names");
        for (StateFormDef form : names.stateForms().values()) {
            for (IdeologyId ideology : form.ideologies()) {
                if (!ideologyMap.containsKey(ideology)) {
                    throw unknown("state_form." + form.id() + ".ideologies", ideology);
                }
            }
            for (SubIdeologyId sub : form.subIdeologies()) {
                if (!owners.containsKey(sub)) {
                    throw unknown("state_form." + form.id() + ".sub_ideologies", sub);
                }
            }
        }
        // Інакше генератор не зможе скласти повну назву державі з цією підкласифікацією.
        for (SubIdeologyId sub : owners.keySet()) {
            if (stateFormsFor(sub).isEmpty()) {
                throw new ValidationException(
                        ErrorCode.MISSING_DEFINITION, ErrorDetails.of("field", "state_forms", "value", sub));
            }
        }

        this.backstory = Objects.requireNonNull(backstory, "backstory");
        this.streaks = Objects.requireNonNull(streaks, "streaks");
        this.religions = Objects.requireNonNull(religions, "religions");
        TreeSet<String> regimeTags = new TreeSet<>();
        for (IdeologyDef ideology : ideologyMap.values()) {
            regimeTags.addAll(ideology.tags());
            ideology.subIdeologies().forEach(sub -> regimeTags.addAll(sub.tags()));
        }
        // Колесо релігії держави крутиться одразу після ладу: інших міток держава ще не має.
        for (String tag : religions.stateReligion().secular().referencedTags()) {
            if (!regimeTags.contains(tag)) {
                throw unknown("state_religion.secular.tags", tag);
            }
        }
        TreeSet<String> known = new TreeSet<>(backstory.producedTags());
        known.addAll(streaks.producedTags());
        known.addAll(regimeTags);
        known.addAll(religions.producedTags());
        levelMap.values().forEach(level -> known.addAll(level.tags()));
        nuclearMap.values().forEach(status -> known.addAll(status.tags()));
        gdpMap.values().forEach(gdp -> known.addAll(gdp.tags()));
        hdiMap.values().forEach(hdi -> known.addAll(hdi.tags()));
        armyMap.values().forEach(army -> known.addAll(army.tags()));
        trainingMap.values().forEach(training -> known.addAll(training.tags()));
        known.addAll(Objects.requireNonNull(map, "map").producedTags());
        for (BackstoryFragmentDef fragment : backstory.fragments().values()) {
            for (String tag : fragment.referencedTags()) {
                if (!known.contains(tag)) {
                    throw unknown("backstory." + fragment.id() + ".tags", tag);
                }
            }
        }
        for (PersonKindDef kind : kindMap.values()) {
            for (String tag : kind.weightTags().keySet()) {
                if (!known.contains(tag)) {
                    throw unknown("person_kind." + kind.kind().key() + ".weight_tags", tag);
                }
            }
        }

        this.map = Objects.requireNonNull(map, "map");
        this.balance = Objects.requireNonNull(balance, "balance");
        checkMapFitsWorld(map, balance.world());
        checkPlacementFitsWorld(map, balance.world());
        this.economy = Objects.requireNonNull(economy, "economy");
        this.buildings = Objects.requireNonNull(buildings, "buildings");
        for (BuildingsDef.BuildingDef building : buildings.buildings()) {
            for (IdeologyId ideology : building.ideologyCostBp().keySet()) {
                if (!ideologyMap.containsKey(ideology)) {
                    throw unknown("buildings." + building.id() + ".ideology_cost_bp", ideology);
                }
            }
        }

        this.events = Objects.requireNonNull(events, "events");
        validateEvents(this.events, ideologyMap, owners, religions, names, known);
    }

    private static void validateEvents(
            EventContent events,
            TreeMap<IdeologyId, IdeologyDef> ideologies,
            TreeMap<SubIdeologyId, IdeologyId> subIdeologyOwners,
            ReligionContent religions,
            NameContent names,
            TreeSet<String> generationTags) {
        for (IdeologyId ideology : events.referencedIdeologies()) {
            if (!ideologies.containsKey(ideology)) {
                throw unknown("events.ideology", ideology);
            }
        }
        for (SubIdeologyId sub : events.referencedSubIdeologies()) {
            if (!subIdeologyOwners.containsKey(sub)) {
                throw unknown("events.sub_ideology", sub);
            }
        }
        for (AspectId aspect : events.referencedAspects()) {
            if (religions.aspect(aspect).isEmpty()) {
                throw unknown("events.religion_aspect", aspect);
            }
        }
        for (DogmaId dogma : events.referencedDogmas()) {
            if (religions.dogma(dogma).isEmpty()) {
                throw unknown("events.religion_dogma", dogma);
            }
        }
        for (StateFormId form : events.referencedStateForms()) {
            if (!names.stateForms().containsKey(form)) {
                throw unknown("country_template.name.form", form);
            }
        }
        TreeSet<String> eventKnownTags = new TreeSet<>(generationTags);
        eventKnownTags.addAll(events.producedTags());
        for (String tag : events.referencedTags()) {
            if (!eventKnownTags.contains(tag)) {
                throw unknown("events.tags", tag);
            }
        }
    }

    /**
     * Шаблон карти мусить уміщатися в межі кількості провінцій: найменший світ — мінімум провінцій на кожен материк,
     * найбільший — сітку з морем. Інакше генерація карти падала б лише на деяких seed-ах.
     */
    private static void checkMapFitsWorld(MapContent map, WorldBalanceDef world) {
        int minProvinces = map.continents().minProvinces();
        for (MapTemplateDef template : map.templates()) {
            String field = "map_template." + template.id();
            long needed = (long) template.continents().max() * minProvinces;
            if (world.provinces().min() < needed) {
                throw new ValidationException(
                        ErrorCode.VALUE_OUT_OF_RANGE,
                        ErrorDetails.of(
                                "field",
                                field + ".continents.max",
                                "value",
                                world.provinces().min(),
                                "min",
                                needed));
            }
            int cells = template.gridCells(world.provinces().max());
            if (cells > MapGridDef.MAX_CELLS) {
                throw new ValidationException(
                        ErrorCode.VALUE_OUT_OF_RANGE,
                        ErrorDetails.of("field", field + ".land_pct", "value", cells, "max", MapGridDef.MAX_CELLS));
            }
        }
    }

    /**
     * Кожна держава мусить знайти материк, де їй вистачить мінімуму провінцій (ADR 0033): найменший материк за
     * найбільшої частки нічийних земель приймає хоча б одну державу, а суходолу будь-якого світу вистачає на мінімум
     * кожній державі з запасом на округлення по материках ({@code держав + материків} мінімумів). Інакше розміщення
     * падало б лише на деяких seed-ах.
     */
    private static void checkPlacementFitsWorld(MapContent map, WorldBalanceDef world) {
        int minimum = map.placement().minProvinces();
        long claimableBp = 10_000L - world.unclaimedBp().max();
        long smallest = map.continents().minProvinces() * claimableBp / 10_000;
        if (smallest < minimum) {
            throw new ValidationException(
                    ErrorCode.VALUE_OUT_OF_RANGE,
                    ErrorDetails.of("field", "placement.min_provinces", "value", minimum, "max", smallest));
        }
        for (MapTemplateDef template : map.templates()) {
            int continents = template.continents().max();
            for (int countries = 1; countries <= WorldLimits.MAX_COUNTRIES; countries++) {
                long provinces = Math.clamp(
                        (long) countries * world.provincesPerCountry().min() * template.provincesPct() / 100,
                        world.provinces().min(),
                        world.provinces().max());
                long claimable = provinces * claimableBp / 10_000 - continents;
                long needed = (long) minimum * (countries + continents);
                if (claimable < needed) {
                    throw new ValidationException(
                            ErrorCode.VALUE_OUT_OF_RANGE,
                            ErrorDetails.of(
                                    "field",
                                    "map_template." + template.id() + ".provinces_pct",
                                    "value",
                                    claimable,
                                    "min",
                                    needed,
                                    "countries",
                                    countries));
                }
            }
        }
    }

    /** Хеш вихідних файлів контенту: однаковий на всіх машинах для однакових файлів. */
    public String hash() {
        return hash;
    }

    public SortedMap<IdeologyId, IdeologyDef> ideologies() {
        return ideologies;
    }

    /** Ідеології в порядку контенту — порядок секторів колеса ідеології. */
    public List<IdeologyDef> ideologiesInContentOrder() {
        return ideologiesInContentOrder;
    }

    public Optional<IdeologyDef> ideology(IdeologyId id) {
        return Optional.ofNullable(ideologies.get(id));
    }

    /** Підкласифікація за id, серед усіх ідеологій. */
    public Optional<SubIdeologyDef> subIdeology(SubIdeologyId id) {
        return ideologyOf(id).flatMap(ideology -> ideology.subIdeology(id));
    }

    /** Ідеологія, якій належить підкласифікація. */
    public Optional<IdeologyDef> ideologyOf(SubIdeologyId id) {
        return Optional.ofNullable(subIdeologyOwners.get(id)).map(ideologies::get);
    }

    public SortedMap<DoctrineId, DoctrineDef> doctrines() {
        return doctrines;
    }

    public Optional<DoctrineDef> doctrine(DoctrineId id) {
        return Optional.ofNullable(doctrines.get(id));
    }

    public SortedMap<ResourceId, ResourceDef> resources() {
        return resources;
    }

    public Optional<ResourceDef> resource(ResourceId id) {
        return Optional.ofNullable(resources.get(id));
    }

    /** Галузі технологій у порядку enum; визначено кожну. */
    public SortedMap<TechBranch, TechBranchDef> techBranches() {
        return techBranches;
    }

    public TechBranchDef techBranch(TechBranch branch) {
        return techBranches.get(Objects.requireNonNull(branch, "branch"));
    }

    /** Рівні розвиненості від {@link Development#MIN} до {@link Development#MAX}; визначено кожен. */
    public SortedMap<Integer, DevelopmentLevelDef> developmentLevels() {
        return developmentLevels;
    }

    /** @throws ValidationException якщо рівень поза {@link Development#MIN}..{@link Development#MAX} */
    public DevelopmentLevelDef developmentLevel(int level) {
        return developmentLevels.get(Development.check("development_level", level));
    }

    /** Ядерні статуси в порядку enum; визначено кожен. */
    public SortedMap<NuclearStatus, NuclearStatusDef> nuclearStatuses() {
        return nuclearStatuses;
    }

    public NuclearStatusDef nuclearStatus(NuclearStatus status) {
        return nuclearStatuses.get(Objects.requireNonNull(status, "status"));
    }

    /** Рівні ВВП на душу від найбіднішого до найбагатшого — порядок секторів колеса ВВП; хоча б один. */
    public List<GdpLevelDef> gdpLevels() {
        return gdpLevels;
    }

    public Optional<GdpLevelDef> gdpLevel(GdpLevelId id) {
        return Optional.ofNullable(gdpLevelsById.get(Objects.requireNonNull(id, "id")));
    }

    /** Рівні ІЛР від найнижчого до найвищого — порядок секторів колеса ІЛР; хоча б один. */
    public List<HdiLevelDef> hdiLevels() {
        return hdiLevels;
    }

    public Optional<HdiLevelDef> hdiLevel(HdiLevelId id) {
        return Optional.ofNullable(hdiLevelsById.get(Objects.requireNonNull(id, "id")));
    }

    /** Рівні розміру армії від найменшої до найбільшої — порядок секторів колеса розміру армії; хоча б один. */
    public List<ArmySizeDef> armySizes() {
        return armySizes;
    }

    public Optional<ArmySizeDef> armySize(ArmySizeId id) {
        return Optional.ofNullable(armySizesById.get(Objects.requireNonNull(id, "id")));
    }

    /**
     * Рівні вишколу від {@link Training#MIN} до {@link Training#MAX} — від ополчення до еліти, порядок секторів
     * колеса вишколу; визначено кожен.
     */
    public SortedMap<Integer, TrainingLevelDef> trainingLevels() {
        return trainingLevels;
    }

    /** @throws ValidationException якщо рівень поза {@link Training#MIN}..{@link Training#MAX} */
    public TrainingLevelDef trainingLevel(int level) {
        return trainingLevels.get(Training.check("training_level", level));
    }

    /** Типи постатей у порядку enum; визначено кожен. */
    public SortedMap<PersonKind, PersonKindDef> personKinds() {
        return personKinds;
    }

    public PersonKindDef personKind(PersonKind kind) {
        return personKinds.get(Objects.requireNonNull(kind, "kind"));
    }

    public SortedMap<TraitId, TraitDef> traits() {
        return traits;
    }

    public Optional<TraitDef> trait(TraitId id) {
        return Optional.ofNullable(traits.get(id));
    }

    /** Риси, доступні постаті цього типу, за id; хоча б одна. */
    public List<TraitDef> traitsFor(PersonKind kind) {
        Objects.requireNonNull(kind, "kind");
        return traits.values().stream().filter(trait -> trait.allows(kind)).toList();
    }

    /**
     * Чи можуть дві різні риси бути в однієї постаті. Несумісність симетрична: досить, щоб її вказала одна з рис.
     *
     * @throws ValidationException з {@link ErrorCode#UNKNOWN_REFERENCE}, якщо риси немає в контенті
     */
    public boolean compatible(TraitId a, TraitId b) {
        TraitDef first = known(a);
        TraitDef second = known(b);
        return !a.equals(b)
                && !first.incompatible().contains(b)
                && !second.incompatible().contains(a);
    }

    /** Назви держав: стилі коренів, парадигми відмінювання, форми державності. */
    public NameContent names() {
        return names;
    }

    /**
     * Форми державності, доступні підкласифікації, за id; хоча б одна.
     *
     * @throws ValidationException з {@link ErrorCode#UNKNOWN_REFERENCE}, якщо підкласифікації немає в контенті
     */
    public List<StateFormDef> stateFormsFor(SubIdeologyId subIdeology) {
        IdeologyId ideology = subIdeologyOwners.get(Objects.requireNonNull(subIdeology, "subIdeology"));
        if (ideology == null) {
            throw unknown("sub_ideology", subIdeology);
        }
        return names.stateForms().values().stream()
                .filter(form -> form.appliesTo(ideology, subIdeology))
                .toList();
    }

    /** Передісторія: фрагменти й словник міток коліс генерації. */
    public BackstoryContent backstory() {
        return backstory;
    }

    /** Колеса стріків генерації: «Золота доба» й «Андердог». */
    public StreakContent streaks() {
        return streaks;
    }

    /** Шаблон релігій світу (GD §25.1): з його частин генеруються релігії. */
    public ReligionContent religions() {
        return religions;
    }

    /** Контент карти: шаблони. */
    public MapContent map() {
        return map;
    }

    /** Числа балансу: колеса, стріки, коридор сили, кількості генерації, розмір світу. */
    public BalanceDef balance() {
        return balance;
    }

    /** Економіка: бюджет, податки, динаміка ВВП/стабільності/ІЛР/науки й колесо економічного циклу. */
    public EconomyDef economy() {
        return economy;
    }

    /** Урбанізація, будівлі, колесо будівництва й колонізація. */
    public BuildingsDef buildings() {
        return buildings;
    }

    /** Події, колеса наслідків і шаблони держав ({@code events/**}, {@code templates/countries/**}). */
    public EventContent events() {
        return events;
    }

    private static ValidationException unknown(String field, Object value) {
        return new ValidationException(ErrorCode.UNKNOWN_REFERENCE, ErrorDetails.of("field", field, "value", value));
    }

    private TraitDef known(TraitId id) {
        TraitDef trait = traits.get(Objects.requireNonNull(id, "trait"));
        if (trait == null) {
            throw new ValidationException(ErrorCode.UNKNOWN_REFERENCE, ErrorDetails.of("field", "trait", "value", id));
        }
        return trait;
    }

    private static <T> List<T> nonEmpty(String field, List<T> values) {
        if (values.isEmpty()) {
            throw new ValidationException(ErrorCode.EMPTY_COLLECTION, ErrorDetails.of("field", field));
        }
        return values;
    }

    private static <K extends Comparable<K>, V> void put(String field, TreeMap<K, V> map, K key, V value) {
        put(field, map, key, key, value);
    }

    /** @param shown ключ у подробицях помилки */
    private static <K extends Comparable<K>, V> void put(
            String field, TreeMap<K, V> map, K key, Object shown, V value) {
        Objects.requireNonNull(value, field);
        if (map.putIfAbsent(key, value) != null) {
            throw new ValidationException(ErrorCode.DUPLICATE_ID, ErrorDetails.of("field", field, "value", shown));
        }
    }
}
