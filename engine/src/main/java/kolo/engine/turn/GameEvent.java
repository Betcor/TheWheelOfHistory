package kolo.engine.turn;

import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.SortedMap;
import java.util.TreeMap;
import kolo.engine.content.event.EventVisibility;
import kolo.engine.error.Checks;
import kolo.engine.state.CountryId;
import kolo.engine.state.EventInstanceId;
import kolo.engine.state.EventTarget;
import kolo.engine.state.RollId;
import kolo.engine.state.Season;

/**
 * Структурована подія звіту року й хроніки (GD §19, §26.7, ADR 0018).
 *
 * @param id унікальний id події ({@code evt_N}); для подій із вибором збігається з id у {@code pendingChoices}
 * @param turn хід, у якому сталася подія
 * @param season сезонна фаза війни або {@code null} поза війною
 * @param type машинний тип події ({@link #TYPE_EVENT_FIRED}, {@link #TYPE_ORDER_FAILED}…)
 * @param visibility кому видно подію (туман війни)
 * @param actors держави-учасниці події в детермінованому порядку
 * @param target область події (світ, держава, провінція або релігія)
 * @param data структуровані подробиці події у відсортованій мапі
 * @param rollIds посилання на записи коліс цього року ({@code rol_N})
 * @param importance важливість {@code 1..3} (для анімації й виділення в хроніці)
 * @param tags мітки для хроніки й фільтрації
 */
public record GameEvent(
        EventInstanceId id,
        int turn,
        Season season,
        String type,
        EventVisibility visibility,
        List<CountryId> actors,
        Optional<EventTarget> target,
        SortedMap<String, String> data,
        List<RollId> rollIds,
        int importance,
        List<String> tags) {

    public static final String TYPE_EVENT_FIRED = "EVENT_FIRED";
    public static final String TYPE_EVENT_CHOICE_RESOLVED = "EVENT_CHOICE_RESOLVED";
    public static final String TYPE_ORDER_FAILED = "ORDER_FAILED";
    public static final String TYPE_EFFECT_SKIPPED = "EFFECT_SKIPPED";
    public static final String TYPE_ECONOMIC_CYCLE = "ECONOMIC_CYCLE";
    public static final String TYPE_ECONOMIC_REFORM = "ECONOMIC_REFORM";
    public static final String TYPE_ECONOMY_YEARLY = "ECONOMY_YEARLY";
    public static final String TYPE_CONSTRUCTION_STARTED = "CONSTRUCTION_STARTED";
    public static final String TYPE_CONSTRUCTION_COMPLETED = "CONSTRUCTION_COMPLETED";
    public static final String TYPE_CONSTRUCTION_CANCELLED = "CONSTRUCTION_CANCELLED";
    public static final String TYPE_COLONIZATION = "COLONIZATION";

    public GameEvent {
        Objects.requireNonNull(id, "id");
        Checks.inRange("game_event.turn", turn, 0, Integer.MAX_VALUE);
        Checks.notBlank("game_event.type", type);
        Objects.requireNonNull(visibility, "visibility");
        actors = List.copyOf(Objects.requireNonNull(actors, "actors"));
        Objects.requireNonNull(target, "target");
        TreeMap<String, String> copy = new TreeMap<>();
        for (Map.Entry<String, String> entry :
                Objects.requireNonNull(data, "data").entrySet()) {
            Checks.notBlank("game_event.data.key", entry.getKey());
            copy.put(entry.getKey(), Objects.requireNonNull(entry.getValue(), "game_event.data." + entry.getKey()));
        }
        data = Collections.unmodifiableSortedMap(copy);
        rollIds = List.copyOf(Objects.requireNonNull(rollIds, "rollIds"));
        Checks.inRange("game_event.importance", importance, 1, 3);
        tags = List.copyOf(Objects.requireNonNull(tags, "tags"));
    }
}
