package kolo.engine.state;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.List;
import java.util.Optional;
import java.util.TreeMap;
import java.util.TreeSet;
import kolo.engine.content.event.EventId;
import kolo.engine.error.ErrorCode;
import kolo.engine.error.InvariantViolationException;
import kolo.engine.error.ValidationException;
import kolo.engine.wheel.OutcomeTier;
import kolo.engine.wheel.RollRecord;
import kolo.engine.wheel.RolledSector;
import kolo.engine.wheel.WheelKind;
import org.junit.jupiter.api.Test;

class EventStateTest {

    @Test
    void idsValidateFormatAndCompareByNumber() {
        assertThat(EventInstanceId.of(2)).isLessThan(EventInstanceId.of(10));
        assertThat(RollId.of(2)).isLessThan(RollId.of(10));
        assertThatThrownBy(() -> new EventInstanceId("evt_01"))
                .isInstanceOfSatisfying(
                        ValidationException.class, e -> assertThat(e.code()).isEqualTo(ErrorCode.INVALID_KEY_FORMAT));
        assertThatThrownBy(() -> new RollId("roll_1"))
                .isInstanceOfSatisfying(
                        ValidationException.class, e -> assertThat(e.code()).isEqualTo(ErrorCode.INVALID_KEY_FORMAT));
    }

    @Test
    void rollRecordCanAttachRollId() {
        RollRecord base = new RollRecord(
                new WheelKind("event_watch"),
                List.of(new RolledSector("trigger", 10_000, OutcomeTier.PARTIAL, 50)),
                0,
                List.of(),
                "trigger",
                123,
                0,
                null);
        assertThat(base.id()).isNull();

        RollRecord withId = base.withId(RollId.of(7));
        assertThat(withId.id()).isEqualTo(RollId.of(7));
        assertThat(withId.kind()).isEqualTo(base.kind());
    }

    @Test
    void deepCopyIsolatesEventStateAndFlags() {
        WorldState original = TestWorldStates.state();
        original.tags().add("world_scar");
        original.flags().put("portal_open", 0);
        original.counters().put("omen_level", 2L);
        original.countries().get(TestWorldStates.FIRST).flags().put("reformed", 0);
        original.countries().get(TestWorldStates.FIRST).counters().put("unrest", 5L);
        original.provinces().get(TestWorldStates.FIRST_CAPITAL).flags().put("blessed", 0);
        original.provinces().get(TestWorldStates.FIRST_CAPITAL).counters().put("devastation", 3L);
        original.recordEventFired(new EventId("omen"), EventTarget.WORLD, 0);
        long seq = original.takeId();
        original.eventQueue().add(new QueuedEvent(3, seq, new EventId("breach"), EventTarget.WORLD, new TreeMap<>()));
        EventInstanceId pendingId = EventInstanceId.of(original.takeId());
        original.pendingChoices()
                .put(
                        pendingId,
                        new PendingEventChoice(
                                pendingId,
                                new EventId("crisis"),
                                EventTarget.of(TestWorldStates.FIRST),
                                Optional.of(TestWorldStates.FIRST),
                                0,
                                new TreeMap<>()));
        original.setNextGlobalEventTurn(5);
        original.setLastExtraordinaryTurn(0);
        WorldInvariants.check(original);

        WorldState copy = original.deepCopy();
        assertThat(copy).isEqualTo(original);

        copy.tags().add("other");
        copy.flags().put("other_flag", 0);
        copy.counters().put("omen_level", 99L);
        copy.countries().get(TestWorldStates.FIRST).flags().put("mutated", 0);
        copy.provinces().get(TestWorldStates.FIRST_CAPITAL).counters().put("devastation", 9L);
        copy.eventQueue().clear();
        copy.pendingChoices().clear();
        copy.firedEvents().clear();

        assertThat(original.tags()).containsExactly("world_scar");
        assertThat(original.flags()).containsOnlyKeys("portal_open");
        assertThat(original.counters()).containsEntry("omen_level", 2L);
        assertThat(original.countries().get(TestWorldStates.FIRST).flags()).containsOnlyKeys("reformed");
        assertThat(original.provinces().get(TestWorldStates.FIRST_CAPITAL).counters())
                .containsEntry("devastation", 3L);
        assertThat(original.eventQueue()).hasSize(1);
        assertThat(original.pendingChoices()).hasSize(1);
        assertThat(original.firedEvents()).hasSize(1);
    }

    @Test
    void religionWithHelpersPreserveImmutability() {
        Religion faith = TestWorldStates.state().religions().get(TestWorldStates.FAITH);
        TreeMap<String, Integer> flags = new TreeMap<>();
        flags.put("reformed", 2);
        TreeMap<String, Long> counters = new TreeMap<>();
        counters.put("fervor", 10L);
        TreeSet<String> tags = new TreeSet<>(faith.tags());
        tags.add("reformed_church");

        Religion updated = faith.withTags(tags).withFlags(flags).withCounters(counters);

        assertThat(faith.flags()).isEmpty();
        assertThat(faith.counters()).isEmpty();
        assertThat(updated.tags()).contains("reformed_church");
        assertThat(updated.flags()).containsEntry("reformed", 2);
        assertThat(updated.counters()).containsEntry("fervor", 10L);
    }

    @Test
    void invariantsRejectInvalidEventState() {
        WorldState badFlagTurn = TestWorldStates.state();
        badFlagTurn.flags().put("future", 5);
        assertInvariant(badFlagTurn, "world_flags");

        WorldState badCountryFlag = TestWorldStates.state();
        badCountryFlag.countries().get(TestWorldStates.FIRST).flags().put("future", 1);
        assertInvariant(badCountryFlag, "country_flags");

        WorldState badFiredTurn = TestWorldStates.state();
        badFiredTurn.recordEventFired(new EventId("future_evt"), EventTarget.WORLD, 3);
        assertInvariant(badFiredTurn, "fired_event_turn");

        WorldState badChooser = TestWorldStates.state();
        EventInstanceId id = EventInstanceId.of(badChooser.takeId());
        badChooser
                .pendingChoices()
                .put(
                        id,
                        new PendingEventChoice(
                                id,
                                new EventId("ev"),
                                EventTarget.WORLD,
                                Optional.of(CountryId.of(99)),
                                0,
                                new TreeMap<>()));
        assertInvariant(badChooser, "pending_choice_chooser");

        WorldState collidingSeq = TestWorldStates.state();
        collidingSeq.eventQueue().add(new QueuedEvent(2, 0, new EventId("ev"), EventTarget.WORLD, new TreeMap<>()));
        assertInvariant(collidingSeq, "id_seq_unique");

        WorldState futureExtraordinary = TestWorldStates.state();
        futureExtraordinary.setLastExtraordinaryTurn(5);
        assertInvariant(futureExtraordinary, "last_extraordinary_turn");
    }

    private static void assertInvariant(WorldState state, String check) {
        assertThatThrownBy(() -> WorldInvariants.check(state))
                .isInstanceOfSatisfying(
                        InvariantViolationException.class,
                        e -> assertThat(e.details()).containsEntry("check", check));
    }
}
