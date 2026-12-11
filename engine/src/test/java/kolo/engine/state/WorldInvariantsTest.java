package kolo.engine.state;

import static kolo.engine.state.TestWorldStates.FAITH;
import static kolo.engine.state.TestWorldStates.FIRST;
import static kolo.engine.state.TestWorldStates.FIRST_CAPITAL;
import static kolo.engine.state.TestWorldStates.LEADER;
import static kolo.engine.state.TestWorldStates.SECOND;
import static kolo.engine.state.TestWorldStates.SECOND_CAPITAL;
import static kolo.engine.state.TestWorldStates.UNCLAIMED;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.List;
import java.util.function.Consumer;
import kolo.engine.content.BuildingId;
import kolo.engine.error.InvariantViolationException;
import org.junit.jupiter.api.Test;

class WorldInvariantsTest {

    @Test
    void validStatePasses() {
        assertThatCode(() -> WorldInvariants.check(TestWorldStates.state())).doesNotThrowAnyException();
    }

    @Test
    void provincesAreExactlyTheLand() {
        assertViolation("provinces_are_land", state -> state.provinces().remove(UNCLAIMED));
        assertViolation(
                "provinces_are_land",
                state -> state.provinces().put(ProvinceId.of(3), TestWorldStates.province(ProvinceId.of(3), null, 0)));
    }

    @Test
    void provincesReferToExistingCountries() {
        assertViolation(
                "province_owner", state -> state.provinces().get(UNCLAIMED).setOwner(CountryId.of(9)));
        assertViolation(
                "province_controller", state -> state.provinces().get(UNCLAIMED).setController(CountryId.of(9)));
    }

    @Test
    void capitalIsOwnedByTheCountry() {
        assertViolation("capital_owned", state -> state.countries().get(FIRST).setCapital(SECOND_CAPITAL));
        assertViolation(
                "capital_owned", state -> state.provinces().get(SECOND_CAPITAL).setOwner(FIRST));
    }

    @Test
    void countryValuesStayInBounds() {
        assertViolation(
                "country_religion", state -> state.countries().get(SECOND).setReligion(ReligionId.of(9)));
        assertViolation("country_hdi", state -> state.countries().get(FIRST).setHdi(101));
        assertViolation("army_share_bp", state -> state.countries().get(FIRST).setArmyShareBp(10_001));
        assertViolation("training", state -> state.countries().get(FIRST).setTraining(Training.MAX + 1));
        assertViolation("warheads", state -> state.countries().get(FIRST).setNuclear(NuclearStatus.ARSENAL, 0));
        assertViolation("warheads", state -> state.countries().get(FIRST).setNuclear(NuclearStatus.PROGRAM, 2));
        assertViolation("fate_tokens", state -> state.countries().get(FIRST).setFateTokens(FateTokens.MAX + 1));
        assertViolation("fate_tokens", state -> state.countries().get(FIRST).setFateTokens(-1));
    }

    @Test
    void peopleAndCountriesReferToEachOther() {
        assertViolation(
                "country_people",
                state -> state.countries().get(SECOND).people().add(LEADER));
        assertViolation("country_people", state -> state.people().remove(LEADER));
        assertViolation(
                "person_country", state -> state.countries().get(FIRST).people().clear());
        assertViolation("country_people_unique", state -> {
            List<PersonId> people = state.countries().get(FIRST).people();
            people.add(people.getFirst());
        });
    }

    @Test
    void holyCenterIsAProvince() {
        assertViolation(
                "holy_center",
                state -> state.religions().put(FAITH, TestWorldStates.religion(FAITH, ProvinceId.of(3))));
    }

    @Test
    void sharedCounterIsAheadOfEveryIssuedId() {
        WorldState behind = new WorldState(
                WorldState.SCHEMA_VERSION,
                "0".repeat(64),
                1,
                0,
                3,
                TestWorldStates.map(),
                TestWorldStates.state().countries(),
                TestWorldStates.state().provinces(),
                TestWorldStates.state().people(),
                TestWorldStates.state().religions(),
                List.of());
        assertViolation("next_id_seq", behind);

        // Держава й релігія з тим самим номером лічильника.
        assertViolation("id_seq_unique", state -> {
            state.religions().remove(FAITH);
            state.religions().put(ReligionId.of(1), TestWorldStates.religion(ReligionId.of(1), UNCLAIMED));
            state.countries().get(FIRST).setReligion(ReligionId.of(1));
        });
    }

    @Test
    void urbanizationAndBuildingsStayValid() {
        assertViolation(
                "province_urbanization",
                state -> state.provinces().get(FIRST_CAPITAL).setUrbanization(0));
        assertViolation(
                "province_urbanization",
                state -> state.provinces().get(FIRST_CAPITAL).setUrbanization(6));
        assertViolation(
                "province_buildings_owned",
                state -> state.provinces().get(UNCLAIMED).buildings().add(new BuildingId("bank")));
    }

    @Test
    void projectsAreStructurallyValid() {
        assertThatCode(() -> {
                    WorldState state = TestWorldStates.state();
                    addProject(state, project(state.takeId(), FIRST, FIRST_CAPITAL, ProjectKind.BUILD, "bank", 0, 2));
                    WorldInvariants.check(state);
                })
                .doesNotThrowAnyException();
        assertViolation("project_key", state -> {
            long seq = state.takeId();
            state.projects().put(seq, project(seq + 100, FIRST, FIRST_CAPITAL, ProjectKind.BUILD, "bank", 0, 1));
        });
        assertViolation(
                "project_country",
                state -> addProject(
                        state,
                        project(state.takeId(), CountryId.of(9), FIRST_CAPITAL, ProjectKind.DEVELOP_CITY, null, 0, 1)));
        assertViolation(
                "project_building",
                state -> addProject(
                        state, project(state.takeId(), FIRST, FIRST_CAPITAL, ProjectKind.BUILD, null, 0, 1)));
        assertViolation(
                "project_building",
                state -> addProject(
                        state, project(state.takeId(), FIRST, FIRST_CAPITAL, ProjectKind.DEVELOP_CITY, "bank", 0, 1)));
        assertViolation(
                "project_province_owned",
                state -> addProject(
                        state, project(state.takeId(), FIRST, SECOND_CAPITAL, ProjectKind.DEVELOP_CITY, null, 0, 1)));
        assertViolation(
                "project_started_turn",
                state -> addProject(
                        state, project(state.takeId(), FIRST, FIRST_CAPITAL, ProjectKind.DEVELOP_CITY, null, 1, 2)));
        assertViolation("project_completes_turn", state -> {
            addProject(state, project(state.takeId(), FIRST, FIRST_CAPITAL, ProjectKind.DEVELOP_CITY, null, 0, 1));
            state.setTurn(2);
        });
        assertViolation("project_max_urbanization", state -> {
            state.provinces().get(FIRST_CAPITAL).setUrbanization(Province.MAX_URBANIZATION);
            addProject(state, project(state.takeId(), FIRST, FIRST_CAPITAL, ProjectKind.DEVELOP_CITY, null, 0, 1));
        });
        assertViolation("project_already_built", state -> {
            state.provinces().get(FIRST_CAPITAL).buildings().add(new BuildingId("bank"));
            addProject(state, project(state.takeId(), FIRST, FIRST_CAPITAL, ProjectKind.BUILD, "bank", 0, 1));
        });
        assertViolation("project_duplicate", state -> {
            addProject(state, project(state.takeId(), FIRST, FIRST_CAPITAL, ProjectKind.DEVELOP_CITY, null, 0, 1));
            addProject(state, project(state.takeId(), FIRST, FIRST_CAPITAL, ProjectKind.DEVELOP_CITY, null, 0, 2));
        });
        // Номер проєкту не взято з лічильника.
        assertViolation(
                "next_id_seq",
                state -> addProject(state, project(50, FIRST, FIRST_CAPITAL, ProjectKind.DEVELOP_CITY, null, 0, 1)));
        assertViolation(
                "id_seq_unique",
                state -> addProject(state, project(3, FIRST, FIRST_CAPITAL, ProjectKind.DEVELOP_CITY, null, 0, 1)));
    }

    @Test
    void deepCopyAndEqualsCoverConstruction() {
        WorldState state = TestWorldStates.state();
        addProject(state, project(state.takeId(), FIRST, FIRST_CAPITAL, ProjectKind.BUILD, "bank", 0, 2));
        state.provinces().get(FIRST_CAPITAL).buildings().add(new BuildingId("mine"));
        WorldState copy = state.deepCopy();
        assertThat(copy).isEqualTo(state);
        copy.provinces().get(FIRST_CAPITAL).setUrbanization(4);
        assertThat(copy).isNotEqualTo(state);
        WorldState other = state.deepCopy();
        other.provinces().get(FIRST_CAPITAL).buildings().clear();
        assertThat(state.provinces().get(FIRST_CAPITAL).buildings()).hasSize(1);
        assertThat(other).isNotEqualTo(state);
        WorldState third = state.deepCopy();
        third.projects().clear();
        assertThat(state.projects()).hasSize(1);
        assertThat(third).isNotEqualTo(state);
    }

    private static void addProject(WorldState state, ConstructionProject project) {
        state.projects().put(project.seq(), project);
    }

    private static ConstructionProject project(
            long seq, CountryId country, ProvinceId province, ProjectKind kind, String building, int start, int end) {
        return new ConstructionProject(
                seq,
                country,
                province,
                kind,
                building == null ? null : new BuildingId(building),
                10,
                start,
                end,
                false);
    }

    private static void assertViolation(String check, Consumer<WorldState> change) {
        WorldState state = TestWorldStates.state();
        change.accept(state);
        assertViolation(check, state);
    }

    private static void assertViolation(String check, WorldState state) {
        assertThatThrownBy(() -> WorldInvariants.check(state))
                .isInstanceOfSatisfying(
                        InvariantViolationException.class,
                        e -> assertThat(e.details()).containsEntry("check", check));
    }
}
