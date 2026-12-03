package kolo.engine.content.event;

import java.util.Optional;

/**
 * Статичний тип змінної події: використовується для перевірки посилань {@code $var.prop} і текстових шаблонів
 * {@code {var.genitive}} при завантаженні контенту (ADR 0018).
 */
public enum VarType {
    COUNTRY,
    PROVINCE,
    RELIGION,
    PERSON,
    TEXT;

    /** Тип властивості {@code property} у цієї змінної, або порожньо, якщо такої властивості немає. */
    public Optional<VarType> property(String property) {
        return switch (this) {
            case COUNTRY ->
                switch (property) {
                    case "capital" -> Optional.of(PROVINCE);
                    case "religion" -> Optional.of(RELIGION);
                    default -> Optional.empty();
                };
            case PROVINCE ->
                switch (property) {
                    case "owner", "controller" -> Optional.of(COUNTRY);
                    default -> Optional.empty();
                };
            case RELIGION ->
                switch (property) {
                    case "holy_center" -> Optional.of(PROVINCE);
                    default -> Optional.empty();
                };
            case PERSON ->
                switch (property) {
                    case "country" -> Optional.of(COUNTRY);
                    default -> Optional.empty();
                };
            case TEXT -> Optional.empty();
        };
    }

    /** Відповідна область події, якщо на цю змінну можна перемкнути область ({@code in:} чи {@code scope:}). */
    public Optional<EventScope> toScope() {
        return switch (this) {
            case COUNTRY -> Optional.of(EventScope.COUNTRY);
            case PROVINCE -> Optional.of(EventScope.PROVINCE);
            case RELIGION -> Optional.of(EventScope.RELIGION);
            case PERSON, TEXT -> Optional.empty();
        };
    }

    /** Чи підтримує змінна відмінювання в тексті ({@code {var.genitive}}). */
    public boolean supportsCases() {
        return this != TEXT;
    }

    /** Чи має змінна повну форму назви ({@code {var_full}}). */
    public boolean supportsFullName() {
        return this == COUNTRY;
    }
}
