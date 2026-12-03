package kolo.engine.content.event;

import java.util.Objects;
import java.util.OptionalLong;
import kolo.engine.error.ErrorCode;
import kolo.engine.error.ErrorDetails;
import kolo.engine.error.ValidationException;

/**
 * Цілочисловий діапазон для умов подій ({@code at_least}, {@code below}, {@code between}), межі включно.
 *
 * <p>Принаймні одна межа задана; якщо обидві — {@code min <= max}.
 */
public record LongRange(OptionalLong min, OptionalLong max) {

    public LongRange {
        Objects.requireNonNull(min, "min");
        Objects.requireNonNull(max, "max");
        if (min.isEmpty() && max.isEmpty()) {
            throw new ValidationException(ErrorCode.BLANK_VALUE, ErrorDetails.of("field", "range"));
        }
        if (min.isPresent() && max.isPresent() && min.getAsLong() > max.getAsLong()) {
            throw new ValidationException(
                    ErrorCode.VALUE_OUT_OF_RANGE,
                    ErrorDetails.of(
                            "field",
                            "range.max",
                            "value",
                            max.getAsLong(),
                            "min",
                            min.getAsLong(),
                            "max",
                            Long.MAX_VALUE));
        }
    }

    public static LongRange atLeast(long min) {
        return new LongRange(OptionalLong.of(min), OptionalLong.empty());
    }

    /** Строго менше за {@code limit} ({@code value < limit}). */
    public static LongRange below(long limit) {
        if (limit == Long.MIN_VALUE) {
            throw new ValidationException(
                    ErrorCode.VALUE_OUT_OF_RANGE,
                    ErrorDetails.of(
                            "field", "below", "value", limit, "min", Long.MIN_VALUE + 1, "max", Long.MAX_VALUE));
        }
        return new LongRange(OptionalLong.empty(), OptionalLong.of(limit - 1));
    }

    public static LongRange between(long min, long max) {
        return new LongRange(OptionalLong.of(min), OptionalLong.of(max));
    }

    public boolean matches(long value) {
        return (min.isEmpty() || value >= min.getAsLong()) && (max.isEmpty() || value <= max.getAsLong());
    }

    /** Перевіряє, що задані межі не виходять за допустимий інтервал {@code [allowedMin, allowedMax]}. */
    public void checkWithin(String field, long allowedMin, long allowedMax) {
        if (min.isPresent() && (min.getAsLong() < allowedMin || min.getAsLong() > allowedMax)) {
            throw new ValidationException(
                    ErrorCode.VALUE_OUT_OF_RANGE,
                    ErrorDetails.of("field", field, "value", min.getAsLong(), "min", allowedMin, "max", allowedMax));
        }
        if (max.isPresent() && (max.getAsLong() < allowedMin || max.getAsLong() > allowedMax)) {
            throw new ValidationException(
                    ErrorCode.VALUE_OUT_OF_RANGE,
                    ErrorDetails.of("field", field, "value", max.getAsLong(), "min", allowedMin, "max", allowedMax));
        }
    }
}
