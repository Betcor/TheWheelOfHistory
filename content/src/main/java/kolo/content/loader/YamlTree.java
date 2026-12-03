package kolo.content.loader;

import com.fasterxml.jackson.core.JsonLocation;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.OptionalLong;
import java.util.Set;
import kolo.engine.content.event.LongRange;
import kolo.engine.error.ContentException;
import kolo.engine.error.ErrorCode;
import kolo.engine.error.ErrorDetails;
import kolo.engine.error.ValidationException;
import kolo.engine.state.Stat;

/**
 * Суворе читання YAML-дерева ({@link JsonNode}) для подій і шаблонів: без невідомих ключів і неявних перетворень
 * типів, з точною прив'язкою помилок до файлу й шляху.
 */
final class YamlTree {

    private YamlTree() {}

    static JsonNode parseRoot(String file, byte[] bytes) {
        JsonNode root;
        try {
            root = ContentLoader.MAPPER.readTree(bytes);
        } catch (JsonProcessingException e) {
            throw ContentLoader.malformed(file, e.getLocation(), e.getOriginalMessage(), e);
        } catch (Exception e) {
            throw ContentLoader.malformed(file, JsonLocation.NA, e.getMessage(), e);
        }
        if (root == null || !root.isObject()) {
            throw malformed(file, "", "expected YAML mapping at document root");
        }
        return root;
    }

    static void checkKeys(String file, String location, JsonNode object, Set<String> allowed) {
        requireObject(file, location, object);
        Iterator<String> names = object.fieldNames();
        while (names.hasNext()) {
            String key = names.next();
            if (!allowed.contains(key)) {
                throw malformed(file, join(location, key), "unknown field: " + key);
            }
        }
    }

    static JsonNode requireObject(String file, String location, JsonNode node) {
        if (node == null || !node.isObject()) {
            throw malformed(file, location, "expected mapping");
        }
        return node;
    }

    static JsonNode requireArray(String file, String location, JsonNode node) {
        if (node == null || !node.isArray()) {
            throw malformed(file, location, "expected list");
        }
        return node;
    }

    static JsonNode requireField(String file, String location, JsonNode object, String key) {
        JsonNode value = object.get(key);
        if (value == null || value.isNull()) {
            throw ContentLoader.invalid(
                    file,
                    join(location, key),
                    new ValidationException(ErrorCode.BLANK_VALUE, ErrorDetails.of("field", key)));
        }
        return value;
    }

    static String requireString(String file, String location, JsonNode node) {
        if (node == null || node.isNull()) {
            throw ContentLoader.invalid(
                    file, location, new ValidationException(ErrorCode.BLANK_VALUE, ErrorDetails.of("field", location)));
        }
        if (!node.isTextual()) {
            throw malformed(file, location, "expected string");
        }
        return node.textValue();
    }

    static String requireStringField(String file, String location, JsonNode object, String key) {
        return requireString(file, join(location, key), requireField(file, location, object, key));
    }

    static String optionalStringField(String file, String location, JsonNode object, String key) {
        JsonNode value = object.get(key);
        if (value == null || value.isNull()) {
            return null;
        }
        return requireString(file, join(location, key), value);
    }

    static int requireInt(String file, String location, JsonNode node) {
        if (node == null || node.isNull()) {
            throw ContentLoader.invalid(
                    file, location, new ValidationException(ErrorCode.BLANK_VALUE, ErrorDetails.of("field", location)));
        }
        if (!node.isIntegralNumber() || !node.canConvertToInt()) {
            throw malformed(file, location, "expected integer");
        }
        return node.intValue();
    }

    static int requireIntField(String file, String location, JsonNode object, String key) {
        return requireInt(file, join(location, key), requireField(file, location, object, key));
    }

    static int optionalIntField(String file, String location, JsonNode object, String key, int defaultValue) {
        JsonNode value = object.get(key);
        if (value == null || value.isNull()) {
            return defaultValue;
        }
        return requireInt(file, join(location, key), value);
    }

    static long requireLong(String file, String location, JsonNode node) {
        if (node == null || node.isNull()) {
            throw ContentLoader.invalid(
                    file, location, new ValidationException(ErrorCode.BLANK_VALUE, ErrorDetails.of("field", location)));
        }
        if (!node.isIntegralNumber() || !node.canConvertToLong()) {
            throw malformed(file, location, "expected integer");
        }
        return node.longValue();
    }

    static long optionalLongField(String file, String location, JsonNode object, String key, long defaultValue) {
        JsonNode value = object.get(key);
        if (value == null || value.isNull()) {
            return defaultValue;
        }
        return requireLong(file, join(location, key), value);
    }

    static boolean requireBoolean(String file, String location, JsonNode node) {
        if (node == null || !node.isBoolean()) {
            throw malformed(file, location, "expected boolean");
        }
        return node.booleanValue();
    }

    static boolean optionalBooleanField(
            String file, String location, JsonNode object, String key, boolean defaultValue) {
        JsonNode value = object.get(key);
        if (value == null || value.isNull()) {
            return defaultValue;
        }
        return requireBoolean(file, join(location, key), value);
    }

    static List<String> stringOrList(String file, String location, JsonNode node) {
        if (node.isTextual()) {
            return List.of(node.textValue());
        }
        if (node.isArray()) {
            List<String> items = new ArrayList<>(node.size());
            for (int i = 0; i < node.size(); i++) {
                items.add(requireString(file, location + "[" + i + "]", node.get(i)));
            }
            return items;
        }
        throw malformed(file, location, "expected string or list of strings");
    }

    static List<String> optionalStringList(String file, String location, JsonNode object, String key) {
        JsonNode node = object.get(key);
        if (node == null || node.isNull()) {
            return List.of();
        }
        String fieldLoc = join(location, key);
        requireArray(file, fieldLoc, node);
        List<String> items = new ArrayList<>(node.size());
        for (int i = 0; i < node.size(); i++) {
            items.add(requireString(file, fieldLoc + "[" + i + "]", node.get(i)));
        }
        return items;
    }

    static Map.Entry<String, JsonNode> singleEntry(String file, String location, JsonNode node) {
        requireObject(file, location, node);
        if (node.size() != 1) {
            throw malformed(file, location, "expected mapping with exactly one key");
        }
        return node.properties().iterator().next();
    }

    static LongRange parseRange(String file, String location, JsonNode node) {
        requireObject(file, location, node);
        checkKeys(file, location, node, Set.of("at_least", "below", "between"));
        return parseRangeFields(file, location, node);
    }

    static LongRange parseRangeFields(String file, String location, JsonNode node) {
        JsonNode between = node.get("between");
        JsonNode atLeast = node.get("at_least");
        JsonNode below = node.get("below");
        if (between != null && !between.isNull()) {
            if ((atLeast != null && !atLeast.isNull()) || (below != null && !below.isNull())) {
                throw ContentLoader.invalid(
                        file,
                        location,
                        new ValidationException(
                                ErrorCode.CONFLICTING_FIELDS,
                                ErrorDetails.of("field", "between", "value", atLeast != null ? "at_least" : "below")));
            }
            String loc = join(location, "between");
            requireArray(file, loc, between);
            if (between.size() != 2) {
                throw malformed(file, loc, "between requires exactly two numbers [min, max]");
            }
            long min = requireLong(file, loc + "[0]", between.get(0));
            long max = requireLong(file, loc + "[1]", between.get(1));
            return ContentLoader.at(file, loc, () -> LongRange.between(min, max));
        }
        OptionalLong min = OptionalLong.empty();
        OptionalLong max = OptionalLong.empty();
        if (atLeast != null && !atLeast.isNull()) {
            min = OptionalLong.of(requireLong(file, join(location, "at_least"), atLeast));
        }
        if (below != null && !below.isNull()) {
            long limit = requireLong(file, join(location, "below"), below);
            if (limit == Long.MIN_VALUE) {
                throw ContentLoader.invalid(
                        file,
                        join(location, "below"),
                        new ValidationException(
                                ErrorCode.VALUE_OUT_OF_RANGE,
                                ErrorDetails.of(
                                        "field",
                                        "below",
                                        "value",
                                        limit,
                                        "min",
                                        Long.MIN_VALUE + 1,
                                        "max",
                                        Long.MAX_VALUE)));
            }
            max = OptionalLong.of(limit - 1);
        }
        OptionalLong finalMin = min;
        OptionalLong finalMax = max;
        return ContentLoader.at(file, location, () -> new LongRange(finalMin, finalMax));
    }

    static Stat parseStat(String file, String location, String key) {
        for (Stat stat : Stat.values()) {
            if (stat.name().toLowerCase(Locale.ROOT).equals(key)) {
                return stat;
            }
        }
        throw ContentLoader.invalid(
                file,
                location,
                new ValidationException(ErrorCode.UNKNOWN_REFERENCE, ErrorDetails.of("field", "stat", "value", key)));
    }

    static String join(String parent, String child) {
        return parent.isEmpty() ? child : parent + "." + child;
    }

    static ContentException malformed(String file, String location, String problem) {
        String message = location.isEmpty() ? problem : location + ": " + problem;
        return ContentLoader.malformed(file, JsonLocation.NA, message);
    }
}
