package kolo.engine.turn;

import java.util.Collections;
import java.util.Map;
import java.util.Objects;
import java.util.SortedMap;
import java.util.TreeMap;
import kolo.engine.content.event.EventSignal;
import kolo.engine.content.event.VarType;
import kolo.engine.error.Checks;
import kolo.engine.error.ErrorCode;
import kolo.engine.error.ErrorDetails;
import kolo.engine.error.ValidationException;
import kolo.engine.state.EventTarget;
import kolo.engine.state.EventVar;

/**
 * Сигнал ігрової системи, опублікований під час ходу для фази {@code events} (ADR 0018).
 *
 * <p>Порядок обробки — строго за {@code (signal.key(), target, seq)}.
 */
public record EmittedSignal(EventSignal signal, EventTarget target, long seq, SortedMap<String, EventVar> vars)
        implements Comparable<EmittedSignal> {

    public EmittedSignal {
        Objects.requireNonNull(signal, "signal");
        Objects.requireNonNull(target, "target");
        Checks.inRange("emitted_signal.seq", seq, 0, Long.MAX_VALUE);
        Objects.requireNonNull(vars, "vars");
        TreeMap<String, EventVar> copy = new TreeMap<>();
        for (Map.Entry<String, EventVar> entry : vars.entrySet()) {
            Checks.snakeCase("emitted_signal.vars", entry.getKey());
            copy.put(entry.getKey(), Objects.requireNonNull(entry.getValue(), "emitted_signal.vars." + entry.getKey()));
        }
        for (Map.Entry<String, VarType> required : signal.variables().entrySet()) {
            EventVar present = copy.get(required.getKey());
            if (present == null || present.type() != required.getValue()) {
                throw new ValidationException(
                        ErrorCode.MISSING_DEFINITION,
                        ErrorDetails.of("field", "signal." + signal.key() + ".vars", "value", required.getKey()));
            }
        }
        vars = Collections.unmodifiableSortedMap(copy);
    }

    @Override
    public int compareTo(EmittedSignal other) {
        int bySignal = signal.key().compareTo(other.signal.key());
        if (bySignal != 0) {
            return bySignal;
        }
        int byTarget = target.compareTo(other.target);
        return byTarget != 0 ? byTarget : Long.compare(seq, other.seq);
    }
}
