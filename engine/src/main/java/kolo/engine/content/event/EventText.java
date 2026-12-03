package kolo.engine.content.event;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import kolo.engine.error.Checks;
import kolo.engine.error.ErrorCode;
import kolo.engine.error.ErrorDetails;
import kolo.engine.error.ValidationException;
import kolo.engine.state.GrammaticalCase;
import kolo.engine.state.LocalizedName;
import kolo.engine.state.NounPhrase;

/**
 * Шаблон тексту події (заголовок, опис або текст варіанта вибору), розібраний і перевірений при завантаженні
 * ({@code docs/EVENTS.md §7}).
 *
 * <p>Змінні:
 *
 * <ul>
 *   <li>{@code {year}} — поточний рік;
 *   <li>{@code {var}} і {@code {var.<відмінок>}} — коротка назва сутності або текст (для {@link VarType#TEXT} — лише
 *       без відмінка);
 *   <li>{@code {var_full}} і {@code {var_full.<відмінок>}} — повна назва держави ({@link VarType#COUNTRY}).
 * </ul>
 */
public final class EventText {

    private static final String FULL_SUFFIX = "_full";

    private final String template;
    private final List<Part> parts;

    /** @throws ValidationException з {@link ErrorCode#INVALID_TEMPLATE}, якщо шаблон не розбирається */
    public EventText(String field, String template) {
        Checks.notBlank(field, template);
        if (!template.strip().equals(template)) {
            throw invalid(field, template);
        }
        this.template = template;
        this.parts = parse(field, template);
    }

    public String template() {
        return template;
    }

    /**
     * Перевіряє, що всі змінні шаблону існують у {@code available} і підтримують використані форми й відмінки.
     *
     * @throws ValidationException з {@link ErrorCode#INVALID_TEMPLATE}, якщо змінної чи форми не існує
     */
    public void validateVariables(String field, Map<String, VarType> available) {
        Objects.requireNonNull(available, "available");
        for (Part part : parts) {
            if (part
                    instanceof
                    Variable(String name, boolean full, Optional<GrammaticalCase> grammaticalCase, String raw)) {
                VarType type = available.get(name);
                if (type == null) {
                    throw invalid(field, raw);
                }
                if (full && !type.supportsFullName()) {
                    throw invalid(field, raw);
                }
                if (grammaticalCase.isPresent() && !type.supportsCases()) {
                    throw invalid(field, raw);
                }
            }
        }
    }

    /**
     * Підставляє значення змінних у шаблон.
     *
     * @param values значення змінних за ім'ям
     * @param year поточний рік
     * @throws ValidationException з {@link ErrorCode#BLANK_VALUE} або {@link ErrorCode#INVALID_TEMPLATE}, якщо
     *     змінної бракує або її тип не підтримує форму
     */
    public String render(Map<String, Value> values, int year) {
        Objects.requireNonNull(values, "values");
        StringBuilder out = new StringBuilder();
        for (Part part : parts) {
            switch (part) {
                case Literal(String text) -> out.append(text);
                case Year() -> out.append(year);
                case Variable(String name, boolean full, Optional<GrammaticalCase> grammaticalCase, String raw) -> {
                    Value value = values.get(name);
                    if (value == null) {
                        throw new ValidationException(ErrorCode.BLANK_VALUE, ErrorDetails.of("field", name));
                    }
                    GrammaticalCase targetCase = grammaticalCase.orElse(GrammaticalCase.NOMINATIVE);
                    switch (value) {
                        case Value.CountryName(LocalizedName localized) -> {
                            NounPhrase phrase = full ? localized.fullName() : localized.shortName();
                            out.append(phrase.form(targetCase));
                        }
                        case Value.Inflected(NounPhrase phrase) -> {
                            if (full) {
                                throw invalid("text", raw);
                            }
                            out.append(phrase.form(targetCase));
                        }
                        case Value.Plain(String text) -> {
                            if (full || grammaticalCase.isPresent()) {
                                throw invalid("text", raw);
                            }
                            out.append(text);
                        }
                    }
                }
            }
        }
        return out.toString();
    }

    @Override
    public boolean equals(Object other) {
        return other instanceof EventText text && template.equals(text.template);
    }

    @Override
    public int hashCode() {
        return template.hashCode();
    }

    @Override
    public String toString() {
        return template;
    }

    /** Значення змінної під час рендерингу тексту події. */
    public sealed interface Value permits Value.CountryName, Value.Inflected, Value.Plain {
        record CountryName(LocalizedName name) implements Value {
            public CountryName {
                Objects.requireNonNull(name, "name");
            }
        }

        record Inflected(NounPhrase name) implements Value {
            public Inflected {
                Objects.requireNonNull(name, "name");
            }
        }

        record Plain(String text) implements Value {
            public Plain {
                Checks.notBlank("value.text", text);
            }
        }
    }

    private static List<Part> parse(String field, String template) {
        List<Part> parts = new ArrayList<>();
        int at = 0;
        while (at < template.length()) {
            int open = template.indexOf('{', at);
            int stray = template.indexOf('}', at);
            if (stray >= 0 && (open < 0 || stray < open)) {
                throw invalid(field, template);
            }
            if (open < 0) {
                parts.add(new Literal(template.substring(at)));
                break;
            }
            if (open > at) {
                parts.add(new Literal(template.substring(at, open)));
            }
            int close = template.indexOf('}', open);
            if (close < 0) {
                throw invalid(field, template);
            }
            parts.add(variable(field, template.substring(open + 1, close)));
            at = close + 1;
        }
        return List.copyOf(parts);
    }

    private static Part variable(String field, String rawInner) {
        String raw = "{" + rawInner + "}";
        if (rawInner.equals("year")) {
            return new Year();
        }
        int dot = rawInner.indexOf('.');
        String subject = dot < 0 ? rawInner : rawInner.substring(0, dot);
        Optional<GrammaticalCase> grammaticalCase = Optional.empty();
        if (dot >= 0) {
            grammaticalCase = Optional.of(caseOf(rawInner.substring(dot + 1)).orElseThrow(() -> invalid(field, raw)));
        }
        boolean full = subject.endsWith(FULL_SUFFIX) && subject.length() > FULL_SUFFIX.length();
        String name = full ? subject.substring(0, subject.length() - FULL_SUFFIX.length()) : subject;
        if (!isSnakeCase(name)) {
            throw invalid(field, raw);
        }
        return new Variable(name, full, grammaticalCase, raw);
    }

    private static Optional<GrammaticalCase> caseOf(String key) {
        for (GrammaticalCase grammaticalCase : GrammaticalCase.values()) {
            if (grammaticalCase.key().equals(key)) {
                return Optional.of(grammaticalCase);
            }
        }
        return Optional.empty();
    }

    private static boolean isSnakeCase(String value) {
        if (value.isEmpty() || value.charAt(0) < 'a' || value.charAt(0) > 'z') {
            return false;
        }
        for (int i = 1; i < value.length(); i++) {
            char c = value.charAt(i);
            if (!(c >= 'a' && c <= 'z') && !(c >= '0' && c <= '9') && c != '_') {
                return false;
            }
        }
        return true;
    }

    private static ValidationException invalid(String field, String value) {
        return new ValidationException(ErrorCode.INVALID_TEMPLATE, ErrorDetails.of("field", field, "value", value));
    }

    private sealed interface Part permits Literal, Year, Variable {}

    private record Literal(String text) implements Part {}

    private record Year() implements Part {}

    private record Variable(String name, boolean full, Optional<GrammaticalCase> grammaticalCase, String raw)
            implements Part {}
}
