package kolo.engine.content.event;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import kolo.engine.error.Checks;
import kolo.engine.error.ErrorCode;
import kolo.engine.error.ErrorDetails;
import kolo.engine.error.ValidationException;

/**
 * Посилання на змінну події з необов'язковим ланцюжком властивостей: {@code $religion},
 * {@code $religion.holy_center.owner}.
 */
public record VarRef(String root, List<String> path) {

    public VarRef {
        Checks.snakeCase("var_ref.root", root);
        Objects.requireNonNull(path, "path");
        for (String segment : path) {
            Checks.snakeCase("var_ref.property", segment);
        }
        path = List.copyOf(path);
    }

    /**
     * Розбирає рядок виду {@code $name} або {@code $name.prop1.prop2}.
     *
     * @throws ValidationException з {@link ErrorCode#INVALID_TEMPLATE}, якщо формат порушено
     */
    public static VarRef parse(String field, String raw) {
        Checks.notBlank(field, raw);
        if (!raw.startsWith("$") || raw.length() < 2) {
            throw invalid(field, raw);
        }
        String body = raw.substring(1);
        String[] parts = body.split("\\.", -1);
        List<String> path = new ArrayList<>(Math.max(0, parts.length - 1));
        for (int i = 0; i < parts.length; i++) {
            String segment = parts[i];
            if (!isSnakeCase(segment)) {
                throw invalid(field, raw);
            }
            if (i > 0) {
                path.add(segment);
            }
        }
        return new VarRef(parts[0], path);
    }

    /**
     * Обчислює статичний тип посилання в контексті відомих змінних {@code available}.
     *
     * @throws ValidationException з {@link ErrorCode#INVALID_TEMPLATE}, якщо змінної чи властивості не існує
     */
    public VarType resolve(String field, Map<String, VarType> available) {
        Objects.requireNonNull(available, "available");
        VarType current = available.get(root);
        if (current == null) {
            throw invalid(field, toString());
        }
        for (String property : path) {
            current = current.property(property).orElseThrow(() -> invalid(field, toString()));
        }
        return current;
    }

    @Override
    public String toString() {
        if (path.isEmpty()) {
            return "$" + root;
        }
        return "$" + root + "." + String.join(".", path);
    }

    private static ValidationException invalid(String field, String value) {
        return new ValidationException(ErrorCode.INVALID_TEMPLATE, ErrorDetails.of("field", field, "value", value));
    }

    private static boolean isSnakeCase(String value) {
        if (value == null || value.isEmpty() || value.charAt(0) < 'a' || value.charAt(0) > 'z') {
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
}
