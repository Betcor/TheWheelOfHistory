package kolo.engine.content.event;

import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.SortedMap;
import java.util.TreeMap;
import java.util.TreeSet;
import kolo.engine.content.IdeologyId;
import kolo.engine.error.Checks;
import kolo.engine.error.ErrorCode;
import kolo.engine.error.ErrorDetails;
import kolo.engine.error.ValidationException;
import kolo.engine.state.ControlType;
import kolo.engine.state.Stat;

/**
 * Шаблон держави, яку створюють події ({@code templates/countries/*.yaml}, {@code docs/EVENTS.md §8}).
 *
 * <p>Ідеологія шаблону може бути особливою (напр. {@code infernal}) і не входити до {@code ideologies.yaml} генерації.
 */
public record CountryTemplateDef(
        CountryTemplateId id,
        TemplateNameDef name,
        IdeologyId ideology,
        ControlType control,
        TemplatePersonalityDef personality,
        SortedMap<Stat, Long> stats,
        List<String> techBranches,
        Optional<TemplateArmyDef> army,
        List<String> tags) {

    public CountryTemplateDef {
        Objects.requireNonNull(id, "id");
        Objects.requireNonNull(name, "name");
        Objects.requireNonNull(ideology, "ideology");
        Objects.requireNonNull(control, "control");
        Objects.requireNonNull(personality, "personality");
        Objects.requireNonNull(stats, "stats");
        TreeMap<Stat, Long> statCopy = new TreeMap<>();
        for (Map.Entry<Stat, Long> entry : stats.entrySet()) {
            Stat stat = Objects.requireNonNull(entry.getKey(), "stat");
            Long value = entry.getValue();
            if (value == null) {
                throw new ValidationException(
                        ErrorCode.BLANK_VALUE, ErrorDetails.of("field", "template." + id + ".stats." + stat.name()));
            }
            Checks.inRange("template." + id + ".stats." + stat.name(), value, stat.min(), stat.max());
            statCopy.put(stat, value);
        }
        stats = Collections.unmodifiableSortedMap(statCopy);
        techBranches = uniqueKeys("template." + id + ".tech_branches", techBranches);
        Objects.requireNonNull(army, "army");
        tags = uniqueKeys("template." + id + ".tags", tags);
    }

    private static List<String> uniqueKeys(String field, List<String> keys) {
        Objects.requireNonNull(keys, field);
        TreeSet<String> seen = new TreeSet<>();
        for (String key : keys) {
            Checks.snakeCase(field, key);
            if (!seen.add(key)) {
                throw new ValidationException(ErrorCode.DUPLICATE_ID, ErrorDetails.of("field", field, "value", key));
            }
        }
        return List.copyOf(keys);
    }
}
