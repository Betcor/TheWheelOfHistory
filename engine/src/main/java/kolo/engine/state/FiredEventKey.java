package kolo.engine.state;

import java.util.Objects;
import kolo.engine.content.event.EventId;

/** Ключ історії спрацювань події: пара (id події, область). */
public record FiredEventKey(EventId eventId, EventTarget target) implements Comparable<FiredEventKey> {

    public FiredEventKey {
        Objects.requireNonNull(eventId, "eventId");
        Objects.requireNonNull(target, "target");
    }

    @Override
    public int compareTo(FiredEventKey other) {
        int byEvent = eventId.compareTo(other.eventId);
        return byEvent != 0 ? byEvent : target.compareTo(other.target);
    }
}
