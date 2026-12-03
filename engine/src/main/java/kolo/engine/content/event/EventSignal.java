package kolo.engine.content.event;

import java.util.Collections;
import java.util.SortedMap;
import java.util.TreeMap;

/**
 * Сигнал ігрової системи, на який може реагувати подія з тригером {@code on:} (ADR 0018, {@code docs/EVENTS.md §3}).
 */
public enum EventSignal {
    WAR_DECLARED("war_declared", vars("attacker", VarType.COUNTRY, "defender", VarType.COUNTRY)),
    PROVINCE_OCCUPIED(
            "province_occupied",
            vars("province", VarType.PROVINCE, "occupier", VarType.COUNTRY, "owner", VarType.COUNTRY)),
    CAPITULATION("capitulation", vars("loser", VarType.COUNTRY, "winner", VarType.COUNTRY)),
    REVOLUTION(
            "revolution", vars("country", VarType.COUNTRY, "old_ideology", VarType.TEXT, "new_ideology", VarType.TEXT)),
    TECH_RESEARCHED("tech_researched", vars("country", VarType.COUNTRY, "tech", VarType.TEXT)),
    NUCLEAR_STRIKE("nuclear_strike", vars("attacker", VarType.COUNTRY, "province", VarType.PROVINCE)),
    HOLY_CENTER_CAPTURED(
            "holy_center_captured",
            vars("religion", VarType.RELIGION, "province", VarType.PROVINCE, "actor", VarType.COUNTRY)),
    HOLY_CENTER_DESTROYED(
            "holy_center_destroyed",
            vars("religion", VarType.RELIGION, "province", VarType.PROVINCE, "actor", VarType.COUNTRY)),
    PERSON_DIED("person_died", vars("person", VarType.PERSON, "country", VarType.COUNTRY)),
    ERA_CHANGED("era_changed", vars("old_era", VarType.TEXT, "new_era", VarType.TEXT)),
    COUNTRY_SPAWNED("country_spawned", vars("country", VarType.COUNTRY, "template", VarType.TEXT));

    private final String key;
    private final SortedMap<String, VarType> variables;

    EventSignal(String key, SortedMap<String, VarType> variables) {
        this.key = key;
        this.variables = variables;
    }

    /** Ключ у YAML. */
    public String key() {
        return key;
    }

    /** Змінні, які гарантовано передає цей сигнал. */
    public SortedMap<String, VarType> variables() {
        return variables;
    }

    private static SortedMap<String, VarType> vars(String k1, VarType t1, String k2, VarType t2) {
        TreeMap<String, VarType> map = new TreeMap<>();
        map.put(k1, t1);
        map.put(k2, t2);
        return Collections.unmodifiableSortedMap(map);
    }

    private static SortedMap<String, VarType> vars(
            String k1, VarType t1, String k2, VarType t2, String k3, VarType t3) {
        TreeMap<String, VarType> map = new TreeMap<>();
        map.put(k1, t1);
        map.put(k2, t2);
        map.put(k3, t3);
        return Collections.unmodifiableSortedMap(map);
    }
}
