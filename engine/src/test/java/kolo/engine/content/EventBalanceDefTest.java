package kolo.engine.content;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.List;
import kolo.engine.error.ErrorCode;
import kolo.engine.error.ValidationException;
import org.junit.jupiter.api.Test;

class EventBalanceDefTest {

    private static final List<EventBalanceDef.GlobalIntervalDef> VALID_INTERVAL =
            List.of(new EventBalanceDef.GlobalIntervalDef(3, 4_000), new EventBalanceDef.GlobalIntervalDef(6, 6_000));

    @Test
    void acceptsValidEventBalance() {
        EventBalanceDef def =
                new EventBalanceDef(VALID_INTERVAL, new CountRange(1, 2), new CountRange(1, 1), 3, 10, 25);

        assertThat(def.globalInterval()).hasSize(2);
        assertThat(def.maxChainDepth()).isEqualTo(3);
        assertThat(def.extraordinaryMinTurn()).isEqualTo(10);
        assertThat(def.extraordinaryCooldownYears()).isEqualTo(25);
    }

    @Test
    void rejectsInvalidGlobalInterval() {
        assertCode(
                () -> new EventBalanceDef(List.of(), new CountRange(1, 1), new CountRange(1, 1), 3, 10, 25),
                ErrorCode.EMPTY_COLLECTION);
        assertCode(
                () -> new EventBalanceDef(
                        List.of(
                                new EventBalanceDef.GlobalIntervalDef(5, 5_000),
                                new EventBalanceDef.GlobalIntervalDef(3, 5_000)),
                        new CountRange(1, 1),
                        new CountRange(1, 1),
                        3,
                        10,
                        25),
                ErrorCode.OUT_OF_ORDER);
        assertCode(
                () -> new EventBalanceDef(
                        List.of(new EventBalanceDef.GlobalIntervalDef(3, 9_999)),
                        new CountRange(1, 1),
                        new CountRange(1, 1),
                        3,
                        10,
                        25),
                ErrorCode.VALUE_OUT_OF_RANGE);
        assertCode(() -> new EventBalanceDef.GlobalIntervalDef(0, 10_000), ErrorCode.VALUE_OUT_OF_RANGE);
        assertCode(() -> new EventBalanceDef.GlobalIntervalDef(3, 0), ErrorCode.VALUE_OUT_OF_RANGE);
    }

    @Test
    void rejectsOutOfRangeLimits() {
        assertCode(
                () -> new EventBalanceDef(VALID_INTERVAL, new CountRange(0, 11), new CountRange(1, 1), 3, 10, 25),
                ErrorCode.VALUE_OUT_OF_RANGE);
        assertCode(
                () -> new EventBalanceDef(VALID_INTERVAL, new CountRange(1, 1), new CountRange(0, 11), 3, 10, 25),
                ErrorCode.VALUE_OUT_OF_RANGE);
        assertCode(
                () -> new EventBalanceDef(VALID_INTERVAL, new CountRange(1, 1), new CountRange(1, 1), 0, 10, 25),
                ErrorCode.VALUE_OUT_OF_RANGE);
        assertCode(
                () -> new EventBalanceDef(VALID_INTERVAL, new CountRange(1, 1), new CountRange(1, 1), 3, -1, 25),
                ErrorCode.VALUE_OUT_OF_RANGE);
        assertCode(
                () -> new EventBalanceDef(VALID_INTERVAL, new CountRange(1, 1), new CountRange(1, 1), 3, 10, -1),
                ErrorCode.VALUE_OUT_OF_RANGE);
    }

    private static void assertCode(org.assertj.core.api.ThrowableAssert.ThrowingCallable call, ErrorCode code) {
        assertThatThrownBy(call)
                .isInstanceOfSatisfying(
                        ValidationException.class, e -> assertThat(e.code()).isEqualTo(code));
    }
}
