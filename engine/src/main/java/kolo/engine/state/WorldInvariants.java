package kolo.engine.state;

import java.util.Map;
import java.util.Optional;
import java.util.TreeSet;
import kolo.engine.error.ErrorDetails;
import kolo.engine.error.InvariantViolationException;
import kolo.engine.util.Fixed;

/**
 * Інваріанти стану світу (перевіряються після генерації й після кожного ходу). Порушення — баг рушія, а не помилка
 * гравця, тож перевірка кидає {@link InvariantViolationException} з назвою правила в {@code check}.
 */
public final class WorldInvariants {

    private WorldInvariants() {}

    /** @throws InvariantViolationException з першим порушеним правилом */
    public static void check(WorldState state) {
        require(state.schemaVersion() == WorldState.SCHEMA_VERSION, "schema_version", state.schemaVersion());
        checkProvinces(state);
        checkCountries(state);
        checkPeople(state);
        checkReligions(state);
        checkEvents(state);
        checkProjects(state);
        checkIdSequence(state);
    }

    private static void checkProvinces(WorldState state) {
        GameMap map = state.map();
        TreeSet<ProvinceId> land = new TreeSet<>();
        for (int n = 0; n < map.tiles().size(); n++) {
            if (map.tile(n).isLand()) {
                land.add(ProvinceId.of(n));
            }
        }
        require(
                land.equals(state.provinces().keySet()),
                "provinces_are_land",
                state.provinces().size());
        for (Map.Entry<ProvinceId, Province> entry : state.provinces().entrySet()) {
            Province province = entry.getValue();
            require(
                    entry.getKey().equals(province.id()),
                    "province_key",
                    province.id().value());
            requireCountry(state, province.owner(), "province_owner", province.id());
            requireCountry(state, province.controller(), "province_controller", province.id());
            checkFlags(province.flags(), state.turn(), "province_flags");
            require(
                    province.urbanization() >= Province.MIN_URBANIZATION
                            && province.urbanization() <= Province.MAX_URBANIZATION,
                    "province_urbanization",
                    province.id().value());
            require(
                    province.buildings().isEmpty() || province.owner().isPresent(),
                    "province_buildings_owned",
                    province.id().value());
        }
    }

    // Структурні правила проєктів; ліміт слотів залежить від контенту й перевіряється у фазі будівництва.
    private static void checkProjects(WorldState state) {
        TreeSet<String> active = new TreeSet<>();
        for (Map.Entry<Long, ConstructionProject> entry : state.projects().entrySet()) {
            ConstructionProject project = entry.getValue();
            long seq = project.seq();
            require(entry.getKey() == seq, "project_key", seq);
            require(state.countries().containsKey(project.country()), "project_country", seq);
            require((project.kind() == ProjectKind.BUILD) == (project.building() != null), "project_building", seq);
            Province province = state.provinces().get(project.province());
            require(
                    province != null && province.owner().equals(Optional.of(project.country())),
                    "project_province_owned",
                    seq);
            if (province != null) {
                // Місто на максимумі не розвивають, а збудоване не будують удруге.
                require(
                        project.kind() != ProjectKind.DEVELOP_CITY
                                || province.urbanization() < Province.MAX_URBANIZATION,
                        "project_max_urbanization",
                        seq);
                require(
                        project.building() == null || !province.buildings().contains(project.building()),
                        "project_already_built",
                        seq);
            }
            String target = project.province().value() + "/" + project.kind() + "/"
                    + (project.building() == null ? "" : project.building().value());
            require(active.add(target), "project_duplicate", seq);
            require(project.startedTurn() <= state.turn(), "project_started_turn", seq);
            require(project.completesTurn() >= state.turn(), "project_completes_turn", seq);
        }
    }

    private static void checkCountries(WorldState state) {
        for (Map.Entry<CountryId, Country> entry : state.countries().entrySet()) {
            Country country = entry.getValue();
            String id = country.id().value();
            require(entry.getKey().equals(country.id()), "country_key", id);
            Province capital = state.provinces().get(country.capital());
            require(capital != null && capital.owner().equals(Optional.of(country.id())), "capital_owned", id);
            country.religion()
                    .ifPresent(religion -> require(state.religions().containsKey(religion), "country_religion", id));
            require(
                    country.startDevelopment().size() == TechBranch.values().length
                            && country.startDevelopment().values().stream()
                                    .allMatch(level -> level >= Development.MIN && level <= Development.MAX),
                    "start_development",
                    id);
            require(country.hdi() >= Stat.HDI.min() && country.hdi() <= Stat.HDI.max(), "country_hdi", id);
            require(country.gdp() >= Stat.GDP.min(), "country_gdp", id);
            require(
                    country.stability() >= Stat.STABILITY.min() && country.stability() <= Stat.STABILITY.max(),
                    "country_stability",
                    id);
            require(
                    country.hdiProgress() >= -CountryEconomy.HDI_PROGRESS_MAX
                            && country.hdiProgress() <= CountryEconomy.HDI_PROGRESS_MAX,
                    "country_hdi_progress",
                    id);
            require(
                    country.influence() >= Stat.INFLUENCE.min() && country.influence() <= Stat.INFLUENCE.max(),
                    "country_influence",
                    id);
            require(
                    country.legitimacy() >= Stat.LEGITIMACY.min() && country.legitimacy() <= Stat.LEGITIMACY.max(),
                    "country_legitimacy",
                    id);
            require(
                    country.warWeariness() >= Stat.WAR_WEARINESS.min()
                            && country.warWeariness() <= Stat.WAR_WEARINESS.max(),
                    "country_war_weariness",
                    id);
            require(country.science() >= Stat.SCIENCE.min(), "country_science", id);
            require(country.treasury() >= 0, "country_treasury", id);
            require(country.budget() != null, "country_budget", id);
            require(country.taxRateBp() >= 0 && country.taxRateBp() <= Fixed.BP_SCALE, "country_tax_rate_bp", id);
            require(country.economicTrend() != null, "country_economic_trend", id);
            require(
                    country.economicTrendSinceTurn() >= 0 && country.economicTrendSinceTurn() <= state.turn(),
                    "country_economic_trend_since_turn",
                    id);
            require(country.armyShareBp() >= 0 && country.armyShareBp() <= 10_000, "army_share_bp", id);
            require(country.training() >= Training.MIN && country.training() <= Training.MAX, "training", id);
            require(
                    country.nuclear() == NuclearStatus.ARSENAL ? country.warheads() > 0 : country.warheads() == 0,
                    "warheads",
                    id);
            require(country.fateTokens() >= 0 && country.fateTokens() <= FateTokens.MAX, "fate_tokens", id);
            for (PersonId person : country.people()) {
                Person found = state.people().get(person);
                require(found != null && found.country().equals(country.id()), "country_people", person.value());
            }
            require(new TreeSet<>(country.people()).size() == country.people().size(), "country_people_unique", id);
            checkFlags(country.flags(), state.turn(), "country_flags");
        }
    }

    private static void checkPeople(WorldState state) {
        for (Map.Entry<PersonId, Person> entry : state.people().entrySet()) {
            Person person = entry.getValue();
            require(
                    entry.getKey().equals(person.id()),
                    "person_key",
                    person.id().value());
            Country country = state.countries().get(person.country());
            require(
                    country != null && country.people().contains(person.id()),
                    "person_country",
                    person.id().value());
        }
    }

    private static void checkReligions(WorldState state) {
        for (Map.Entry<ReligionId, Religion> entry : state.religions().entrySet()) {
            Religion religion = entry.getValue();
            require(
                    entry.getKey().equals(religion.id()),
                    "religion_key",
                    religion.id().value());
            require(
                    state.provinces().containsKey(religion.holyCenter()),
                    "holy_center",
                    religion.id().value());
            checkFlags(religion.flags(), state.turn(), "religion_flags");
        }
    }

    private static void checkEvents(WorldState state) {
        checkFlags(state.flags(), state.turn(), "world_flags");
        for (Map.Entry<FiredEventKey, FiredEventRecord> entry :
                state.firedEvents().entrySet()) {
            require(
                    entry.getValue().lastTurn() <= state.turn(),
                    "fired_event_turn",
                    entry.getKey().eventId().value());
        }
        for (Map.Entry<EventInstanceId, PendingEventChoice> entry :
                state.pendingChoices().entrySet()) {
            PendingEventChoice choice = entry.getValue();
            require(
                    entry.getKey().equals(choice.id()),
                    "pending_choice_key",
                    choice.id().value());
            require(
                    choice.createdTurn() <= state.turn(),
                    "pending_choice_turn",
                    choice.id().value());
            choice.chooser()
                    .ifPresent(c -> require(state.countries().containsKey(c), "pending_choice_chooser", c.value()));
        }
        state.lastExtraordinaryTurn().ifPresent(turn -> require(turn <= state.turn(), "last_extraordinary_turn", turn));
    }

    private static void checkFlags(Map<String, Integer> flags, int currentTurn, String check) {
        for (Map.Entry<String, Integer> entry : flags.entrySet()) {
            Integer setTurn = entry.getValue();
            require(setTurn != null && setTurn >= 0 && setTurn <= currentTurn, check, entry.getKey());
        }
    }

    // Усі id сутностей, черги й очікуваних виборів беруть номери з одного лічильника: не повторюються й менші за нього.
    private static void checkIdSequence(WorldState state) {
        TreeSet<Long> numbers = new TreeSet<>();
        state.countries().keySet().forEach(id -> numbers.add(id.number()));
        state.people().keySet().forEach(id -> numbers.add(id.number()));
        state.religions().keySet().forEach(id -> numbers.add(id.number()));
        state.pendingChoices().keySet().forEach(id -> numbers.add(id.number()));
        state.eventQueue().forEach(queued -> numbers.add(queued.seq()));
        state.projects().keySet().forEach(numbers::add);
        int issued = state.countries().size()
                + state.people().size()
                + state.religions().size()
                + state.pendingChoices().size()
                + state.eventQueue().size()
                + state.projects().size();
        require(numbers.size() == issued, "id_seq_unique", issued);
        require(numbers.isEmpty() || state.nextIdSeq() > numbers.last(), "next_id_seq", state.nextIdSeq());
    }

    private static void requireCountry(WorldState state, Optional<CountryId> country, String check, ProvinceId at) {
        country.ifPresent(id -> require(state.countries().containsKey(id), check, at.value()));
    }

    private static void require(boolean condition, String check, Object value) {
        if (!condition) {
            throw new InvariantViolationException(ErrorDetails.of("check", check, "value", String.valueOf(value)));
        }
    }
}
