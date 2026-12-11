package kolo.content.loader;

import com.fasterxml.jackson.databind.JsonNode;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.Set;
import java.util.SortedMap;
import java.util.TreeMap;
import kolo.engine.content.AspectId;
import kolo.engine.content.CountRange;
import kolo.engine.content.DogmaId;
import kolo.engine.content.IdeologyId;
import kolo.engine.content.ModifierDef;
import kolo.engine.content.SubIdeologyId;
import kolo.engine.content.event.ChoiceCost;
import kolo.engine.content.event.EffectDef;
import kolo.engine.content.event.EventChoiceDef;
import kolo.engine.content.event.EventChoiceId;
import kolo.engine.content.event.EventCondition;
import kolo.engine.content.event.EventDef;
import kolo.engine.content.event.EventId;
import kolo.engine.content.event.EventOnce;
import kolo.engine.content.event.EventPool;
import kolo.engine.content.event.EventScope;
import kolo.engine.content.event.EventSignal;
import kolo.engine.content.event.EventText;
import kolo.engine.content.event.EventTrigger;
import kolo.engine.content.event.EventVisibility;
import kolo.engine.content.event.EventWheelDef;
import kolo.engine.content.event.EventWheelId;
import kolo.engine.content.event.EventWheelSectorDef;
import kolo.engine.content.event.LongRange;
import kolo.engine.content.event.VarRef;
import kolo.engine.content.event.WheelAdvantageDef;
import kolo.engine.error.ErrorCode;
import kolo.engine.error.ErrorDetails;
import kolo.engine.error.ValidationException;
import kolo.engine.state.NuclearStatus;
import kolo.engine.state.Stat;
import kolo.engine.state.TechBranch;
import kolo.engine.wheel.OutcomeTier;

/** Читає YAML-файли подій ({@code events/**}) у модель {@link EventDef} і {@link EventWheelDef}. */
final class EventLoader {

    private static final Set<String> FILE_KEYS = Set.of("events", "wheels");
    private static final Set<String> EVENT_KEYS = Set.of(
            "id",
            "scope",
            "trigger",
            "conditions",
            "weight",
            "weight_tags",
            "once",
            "cooldown",
            "exclusive_with",
            "visibility",
            "importance",
            "extraordinary",
            "title",
            "text",
            "choices",
            "outcome",
            "effects",
            "deprecated");
    private static final Set<String> CHOICE_KEYS =
            Set.of("id", "text", "requires", "cost", "ai_weight", "default", "outcome", "effects");
    private static final Set<String> WHEEL_KEYS = Set.of("id", "advantage", "sectors");
    private static final Set<String> SECTOR_KEYS = Set.of("id", "tier", "weight", "quality", "effects");

    private EventLoader() {}

    record ParsedFile(List<EventDef> events, List<EventWheelDef> wheels) {}

    static ParsedFile parse(String file, byte[] bytes) {
        JsonNode root = YamlTree.parseRoot(file, bytes);
        YamlTree.checkKeys(file, "", root, FILE_KEYS);

        List<EventDef> events = new ArrayList<>();
        JsonNode eventsNode = root.get("events");
        if (eventsNode != null && !eventsNode.isNull()) {
            YamlTree.requireArray(file, "events", eventsNode);
            for (int i = 0; i < eventsNode.size(); i++) {
                events.add(parseEvent(file, "events[" + i + "]", eventsNode.get(i)));
            }
        }

        List<EventWheelDef> wheels = new ArrayList<>();
        JsonNode wheelsNode = root.get("wheels");
        if (wheelsNode != null && !wheelsNode.isNull()) {
            YamlTree.requireArray(file, "wheels", wheelsNode);
            for (int i = 0; i < wheelsNode.size(); i++) {
                wheels.add(parseWheel(file, "wheels[" + i + "]", wheelsNode.get(i)));
            }
        }

        if (events.isEmpty() && wheels.isEmpty()) {
            throw ContentLoader.invalid(
                    file,
                    "events",
                    new ValidationException(ErrorCode.EMPTY_COLLECTION, ErrorDetails.of("field", "events")));
        }
        return new ParsedFile(events, wheels);
    }

    private static EventDef parseEvent(String file, String loc, JsonNode node) {
        YamlTree.checkKeys(file, loc, node, EVENT_KEYS);

        String rawId = YamlTree.requireStringField(file, loc, node, "id");
        EventId id = ContentLoader.at(file, YamlTree.join(loc, "id"), () -> new EventId(rawId));

        String rawScope = YamlTree.requireStringField(file, loc, node, "scope");
        EventScope scope = ContentLoader.at(
                file,
                YamlTree.join(loc, "scope"),
                () -> ContentKeys.parse("scope", EventScope.values(), EventScope::key, rawScope));

        EventTrigger trigger =
                parseTrigger(file, YamlTree.join(loc, "trigger"), YamlTree.requireField(file, loc, node, "trigger"));

        Optional<EventCondition> conditions = Optional.empty();
        JsonNode condNode = node.get("conditions");
        if (condNode != null && !condNode.isNull()) {
            conditions = Optional.of(parseConditions(file, YamlTree.join(loc, "conditions"), condNode));
        }

        int weight = YamlTree.optionalIntField(file, loc, node, "weight", 0);
        SortedMap<String, Integer> weightTags = parseWeightTags(file, loc, node.get("weight_tags"));
        EventOnce once = parseOnce(file, loc, node.get("once"));
        int cooldown = YamlTree.optionalIntField(file, loc, node, "cooldown", 0);

        List<EventId> exclusiveWith = new ArrayList<>();
        List<String> rawExclusive = YamlTree.optionalStringList(file, loc, node, "exclusive_with");
        for (int i = 0; i < rawExclusive.size(); i++) {
            String other = rawExclusive.get(i);
            exclusiveWith.add(
                    ContentLoader.at(file, YamlTree.join(loc, "exclusive_with[" + i + "]"), () -> new EventId(other)));
        }

        EventVisibility visibility = EventVisibility.PUBLIC;
        String rawVisibility = YamlTree.optionalStringField(file, loc, node, "visibility");
        if (rawVisibility != null) {
            visibility = ContentLoader.at(
                    file,
                    YamlTree.join(loc, "visibility"),
                    () -> ContentKeys.parse(
                            "visibility", EventVisibility.values(), EventVisibility::key, rawVisibility));
        }

        int importance = YamlTree.optionalIntField(file, loc, node, "importance", 1);
        boolean extraordinary = YamlTree.optionalBooleanField(file, loc, node, "extraordinary", false);

        String rawTitle = YamlTree.requireStringField(file, loc, node, "title");
        EventText title = ContentLoader.at(file, YamlTree.join(loc, "title"), () -> new EventText("title", rawTitle));

        String rawText = YamlTree.requireStringField(file, loc, node, "text");
        EventText text = ContentLoader.at(file, YamlTree.join(loc, "text"), () -> new EventText("text", rawText));

        List<EventChoiceDef> choices = parseChoices(file, loc, node.get("choices"));
        Optional<EventWheelId> outcomeWheel = parseOutcome(file, loc, node.get("outcome"));
        List<EffectDef> effects = parseEffects(file, loc, node.get("effects"));
        boolean deprecated = YamlTree.optionalBooleanField(file, loc, node, "deprecated", false);

        EventVisibility finalVisibility = visibility;
        Optional<EventCondition> finalConditions = conditions;
        return ContentLoader.at(
                file,
                loc,
                () -> new EventDef(
                        id,
                        scope,
                        trigger,
                        finalConditions,
                        weight,
                        weightTags,
                        once,
                        cooldown,
                        exclusiveWith,
                        finalVisibility,
                        importance,
                        extraordinary,
                        title,
                        text,
                        choices,
                        outcomeWheel,
                        effects,
                        deprecated));
    }

    private static EventTrigger parseTrigger(String file, String loc, JsonNode node) {
        if (node.isTextual()) {
            if ("queued".equals(node.textValue())) {
                return new EventTrigger.Queued();
            }
            throw YamlTree.malformed(file, loc, "unknown trigger: " + node.textValue());
        }
        Map.Entry<String, JsonNode> entry = YamlTree.singleEntry(file, loc, node);
        String key = entry.getKey();
        JsonNode val = entry.getValue();
        String childLoc = YamlTree.join(loc, key);
        return switch (key) {
            case "pool" -> {
                String rawPool = YamlTree.requireString(file, childLoc, val);
                yield ContentLoader.at(
                        file,
                        childLoc,
                        () -> new EventTrigger.Pool(
                                ContentKeys.parse("pool", EventPool.values(), EventPool::key, rawPool)));
            }
            case "on" -> {
                String rawSignal = YamlTree.requireString(file, childLoc, val);
                yield ContentLoader.at(
                        file,
                        childLoc,
                        () -> new EventTrigger.Signal(
                                ContentKeys.parse("on", EventSignal.values(), EventSignal::key, rawSignal)));
            }
            case "watch" -> {
                YamlTree.checkKeys(file, childLoc, val, Set.of("chance_bp"));
                int chanceBp = YamlTree.requireIntField(file, childLoc, val, "chance_bp");
                yield ContentLoader.at(
                        file, YamlTree.join(childLoc, "chance_bp"), () -> new EventTrigger.Watch(chanceBp));
            }
            default -> throw YamlTree.malformed(file, childLoc, "unknown trigger type: " + key);
        };
    }

    private static SortedMap<String, Integer> parseWeightTags(String file, String loc, JsonNode node) {
        TreeMap<String, Integer> map = new TreeMap<>();
        if (node == null || node.isNull()) {
            return map;
        }
        String fieldLoc = YamlTree.join(loc, "weight_tags");
        YamlTree.requireObject(file, fieldLoc, node);
        for (Map.Entry<String, JsonNode> entry : node.properties()) {
            int value = YamlTree.requireInt(file, YamlTree.join(fieldLoc, entry.getKey()), entry.getValue());
            map.put(entry.getKey(), value);
        }
        return map;
    }

    private static EventOnce parseOnce(String file, String loc, JsonNode node) {
        if (node == null || node.isNull()) {
            return EventOnce.NONE;
        }
        String fieldLoc = YamlTree.join(loc, "once");
        if (node.isBoolean()) {
            return node.booleanValue() ? EventOnce.SCOPE : EventOnce.NONE;
        }
        if (node.isTextual() && "world".equals(node.textValue())) {
            return EventOnce.WORLD;
        }
        throw YamlTree.malformed(file, fieldLoc, "expected boolean or \"world\"");
    }

    private static Optional<EventWheelId> parseOutcome(String file, String loc, JsonNode node) {
        if (node == null || node.isNull()) {
            return Optional.empty();
        }
        String fieldLoc = YamlTree.join(loc, "outcome");
        YamlTree.checkKeys(file, fieldLoc, node, Set.of("wheel"));
        String rawWheel = YamlTree.requireStringField(file, fieldLoc, node, "wheel");
        return Optional.of(ContentLoader.at(file, YamlTree.join(fieldLoc, "wheel"), () -> new EventWheelId(rawWheel)));
    }

    private static List<EventChoiceDef> parseChoices(String file, String loc, JsonNode node) {
        if (node == null || node.isNull()) {
            return List.of();
        }
        String fieldLoc = YamlTree.join(loc, "choices");
        YamlTree.requireArray(file, fieldLoc, node);
        List<EventChoiceDef> choices = new ArrayList<>(node.size());
        for (int i = 0; i < node.size(); i++) {
            String cLoc = fieldLoc + "[" + i + "]";
            JsonNode cNode = node.get(i);
            YamlTree.checkKeys(file, cLoc, cNode, CHOICE_KEYS);
            String rawId = YamlTree.requireStringField(file, cLoc, cNode, "id");
            EventChoiceId id = ContentLoader.at(file, YamlTree.join(cLoc, "id"), () -> new EventChoiceId(rawId));
            String rawText = YamlTree.requireStringField(file, cLoc, cNode, "text");
            EventText text = ContentLoader.at(file, YamlTree.join(cLoc, "text"), () -> new EventText("text", rawText));

            Optional<EventCondition> requires = Optional.empty();
            JsonNode reqNode = cNode.get("requires");
            if (reqNode != null && !reqNode.isNull()) {
                requires = Optional.of(parseConditions(file, YamlTree.join(cLoc, "requires"), reqNode));
            }
            ChoiceCost cost = parseCost(file, cLoc, cNode.get("cost"));
            int aiWeight = YamlTree.requireIntField(file, cLoc, cNode, "ai_weight");
            boolean isDefault = YamlTree.optionalBooleanField(file, cLoc, cNode, "default", false);
            Optional<EventWheelId> outcomeWheel = parseOutcome(file, cLoc, cNode.get("outcome"));
            List<EffectDef> effects = parseEffects(file, cLoc, cNode.get("effects"));

            Optional<EventCondition> finalRequires = requires;
            choices.add(ContentLoader.at(
                    file,
                    cLoc,
                    () -> new EventChoiceDef(
                            id, text, finalRequires, cost, aiWeight, isDefault, outcomeWheel, effects)));
        }
        return choices;
    }

    private static ChoiceCost parseCost(String file, String loc, JsonNode node) {
        if (node == null || node.isNull()) {
            return ChoiceCost.NONE;
        }
        String fieldLoc = YamlTree.join(loc, "cost");
        YamlTree.checkKeys(file, fieldLoc, node, Set.of("treasury", "fate_tokens"));
        long treasury = YamlTree.optionalLongField(file, fieldLoc, node, "treasury", 0);
        int fateTokens = YamlTree.optionalIntField(file, fieldLoc, node, "fate_tokens", 0);
        return ContentLoader.at(file, fieldLoc, () -> new ChoiceCost(treasury, fateTokens));
    }

    static EventCondition parseConditions(String file, String loc, JsonNode node) {
        if (node.isArray()) {
            List<EventCondition> items = new ArrayList<>(node.size());
            for (int i = 0; i < node.size(); i++) {
                items.add(parseCondition(file, loc + "[" + i + "]", node.get(i)));
            }
            return ContentLoader.at(file, loc, () -> new EventCondition.All(items));
        }
        return parseCondition(file, loc, node);
    }

    private static EventCondition parseCondition(String file, String loc, JsonNode node) {
        YamlTree.requireObject(file, loc, node);
        if (node.has("in")) {
            return parseInScope(file, loc, node);
        }
        Map.Entry<String, JsonNode> entry = YamlTree.singleEntry(file, loc, node);
        String key = entry.getKey();
        JsonNode val = entry.getValue();
        String childLoc = YamlTree.join(loc, key);
        return switch (key) {
            case "all" -> {
                YamlTree.requireArray(file, childLoc, val);
                List<EventCondition> items = new ArrayList<>(val.size());
                for (int i = 0; i < val.size(); i++) {
                    items.add(parseCondition(file, childLoc + "[" + i + "]", val.get(i)));
                }
                yield ContentLoader.at(file, childLoc, () -> new EventCondition.All(items));
            }
            case "any" -> {
                YamlTree.requireArray(file, childLoc, val);
                List<EventCondition> items = new ArrayList<>(val.size());
                for (int i = 0; i < val.size(); i++) {
                    items.add(parseCondition(file, childLoc + "[" + i + "]", val.get(i)));
                }
                yield ContentLoader.at(file, childLoc, () -> new EventCondition.Any(items));
            }
            case "not" -> {
                EventCondition inner = parseCondition(file, childLoc, val);
                yield new EventCondition.Not(inner);
            }
            case "has_tag" -> {
                String tag = YamlTree.requireString(file, childLoc, val);
                yield ContentLoader.at(file, childLoc, () -> new EventCondition.HasTag(tag));
            }
            case "has_any_tag" -> {
                List<String> tags = YamlTree.stringOrList(file, childLoc, val);
                yield ContentLoader.at(file, childLoc, () -> new EventCondition.HasAnyTag(tags));
            }
            case "lacks_tag" -> {
                String tag = YamlTree.requireString(file, childLoc, val);
                yield ContentLoader.at(file, childLoc, () -> new EventCondition.LacksTag(tag));
            }
            case "stat" -> {
                Map.Entry<String, JsonNode> statEntry = YamlTree.singleEntry(file, childLoc, val);
                String statLoc = YamlTree.join(childLoc, statEntry.getKey());
                Stat stat = YamlTree.parseStat(file, statLoc, statEntry.getKey());
                LongRange range = YamlTree.parseRange(file, statLoc, statEntry.getValue());
                yield ContentLoader.at(file, statLoc, () -> new EventCondition.StatCheck(stat, range));
            }
            case "ideology" -> {
                List<String> raw = YamlTree.stringOrList(file, childLoc, val);
                yield ContentLoader.at(
                        file,
                        childLoc,
                        () -> new EventCondition.IdeologyCheck(
                                raw.stream().map(IdeologyId::new).toList()));
            }
            case "sub_ideology" -> {
                List<String> raw = YamlTree.stringOrList(file, childLoc, val);
                yield ContentLoader.at(
                        file,
                        childLoc,
                        () -> new EventCondition.SubIdeologyCheck(
                                raw.stream().map(SubIdeologyId::new).toList()));
            }
            case "development" -> {
                YamlTree.checkKeys(file, childLoc, val, Set.of("branch", "at_least", "below", "between"));
                String rawBranch = YamlTree.requireStringField(file, childLoc, val, "branch");
                TechBranch branch = ContentLoader.at(
                        file,
                        YamlTree.join(childLoc, "branch"),
                        () -> ContentKeys.parse("branch", TechBranch.values(), TechBranch::key, rawBranch));
                LongRange range = YamlTree.parseRangeFields(file, childLoc, val);
                yield ContentLoader.at(file, childLoc, () -> new EventCondition.DevelopmentCheck(branch, range));
            }
            case "nuclear" -> {
                List<String> raw = YamlTree.stringOrList(file, childLoc, val);
                yield ContentLoader.at(
                        file,
                        childLoc,
                        () -> new EventCondition.NuclearCheck(raw.stream()
                                .map(s -> ContentKeys.parse("nuclear", NuclearStatus.values(), NuclearStatus::key, s))
                                .toList()));
            }
            case "secular" -> new EventCondition.SecularCheck(YamlTree.requireBoolean(file, childLoc, val));
            case "religion" -> {
                String rawRef = YamlTree.requireString(file, childLoc, val);
                VarRef ref = ContentLoader.at(file, childLoc, () -> VarRef.parse("religion", rawRef));
                yield new EventCondition.ReligionRefCheck(ref);
            }
            case "religion_aspect" -> {
                List<String> raw = YamlTree.stringOrList(file, childLoc, val);
                yield ContentLoader.at(
                        file,
                        childLoc,
                        () -> new EventCondition.ReligionAspectCheck(
                                raw.stream().map(AspectId::new).toList()));
            }
            case "religion_dogma" -> {
                List<String> raw = YamlTree.stringOrList(file, childLoc, val);
                yield ContentLoader.at(
                        file,
                        childLoc,
                        () -> new EventCondition.ReligionDogmaCheck(
                                raw.stream().map(DogmaId::new).toList()));
            }
            case "year" -> {
                LongRange range = YamlTree.parseRange(file, childLoc, val);
                yield ContentLoader.at(file, childLoc, () -> new EventCondition.YearCheck(range));
            }
            case "turn" -> {
                LongRange range = YamlTree.parseRange(file, childLoc, val);
                yield ContentLoader.at(file, childLoc, () -> new EventCondition.TurnCheck(range));
            }
            case "flag" -> {
                String flag = YamlTree.requireString(file, childLoc, val);
                yield ContentLoader.at(file, childLoc, () -> new EventCondition.FlagCheck(flag));
            }
            case "world_flag" -> {
                String flag = YamlTree.requireString(file, childLoc, val);
                yield ContentLoader.at(file, childLoc, () -> new EventCondition.WorldFlagCheck(flag));
            }
            case "counter" -> {
                Map.Entry<String, JsonNode> cEntry = YamlTree.singleEntry(file, childLoc, val);
                String cLoc = YamlTree.join(childLoc, cEntry.getKey());
                LongRange range = YamlTree.parseRange(file, cLoc, cEntry.getValue());
                yield ContentLoader.at(file, cLoc, () -> new EventCondition.CounterCheck(cEntry.getKey(), range));
            }
            case "world_counter" -> {
                Map.Entry<String, JsonNode> cEntry = YamlTree.singleEntry(file, childLoc, val);
                String cLoc = YamlTree.join(childLoc, cEntry.getKey());
                LongRange range = YamlTree.parseRange(file, cLoc, cEntry.getValue());
                yield ContentLoader.at(file, cLoc, () -> new EventCondition.WorldCounterCheck(cEntry.getKey(), range));
            }
            case "event_fired" -> parseEventFired(file, childLoc, val);
            case "is_player" -> new EventCondition.ControlCheck(YamlTree.requireBoolean(file, childLoc, val));
            case "is_npc" -> new EventCondition.ControlCheck(!YamlTree.requireBoolean(file, childLoc, val));
            case "any_country" -> new EventCondition.AnyCountry(parseConditions(file, childLoc, val));
            case "all_countries" -> new EventCondition.AllCountries(parseConditions(file, childLoc, val));
            case "count_countries" -> {
                YamlTree.checkKeys(file, childLoc, val, Set.of("where", "at_least", "below", "between"));
                EventCondition where = parseConditions(
                        file, YamlTree.join(childLoc, "where"), YamlTree.requireField(file, childLoc, val, "where"));
                LongRange count = YamlTree.parseRangeFields(file, childLoc, val);
                yield ContentLoader.at(file, childLoc, () -> new EventCondition.CountCountries(where, count));
            }
            case "any_neighbor" -> new EventCondition.AnyNeighbor(parseConditions(file, childLoc, val));
            case "any_province" -> new EventCondition.AnyProvince(parseConditions(file, childLoc, val));
            case "any_religion" -> new EventCondition.AnyReligion(parseConditions(file, childLoc, val));
            default -> throw YamlTree.malformed(file, childLoc, "unknown condition: " + key);
        };
    }

    private static EventCondition parseInScope(String file, String loc, JsonNode node) {
        JsonNode inVal = node.get("in");
        String inLoc = YamlTree.join(loc, "in");
        if (inVal.isObject() && node.size() == 1) {
            YamlTree.checkKeys(file, inLoc, inVal, Set.of("target", "where"));
            String rawTarget = YamlTree.requireStringField(file, inLoc, inVal, "target");
            VarRef target =
                    ContentLoader.at(file, YamlTree.join(inLoc, "target"), () -> VarRef.parse("in.target", rawTarget));
            EventCondition where = parseConditions(
                    file, YamlTree.join(inLoc, "where"), YamlTree.requireField(file, inLoc, inVal, "where"));
            return new EventCondition.InScope(target, where);
        }
        if (inVal.isTextual() && node.size() == 2) {
            VarRef target = ContentLoader.at(file, inLoc, () -> VarRef.parse("in", inVal.textValue()));
            com.fasterxml.jackson.databind.node.ObjectNode innerObj = ContentLoader.MAPPER.createObjectNode();
            for (Map.Entry<String, JsonNode> entry : node.properties()) {
                if (!"in".equals(entry.getKey())) {
                    innerObj.set(entry.getKey(), entry.getValue());
                }
            }
            EventCondition inner = parseCondition(file, loc, innerObj);
            return new EventCondition.InScope(target, inner);
        }
        throw YamlTree.malformed(
                file, inLoc, "expected { in: $var, <condition> } or { in: { target: $var, where: ... } }");
    }

    private static EventCondition parseEventFired(String file, String loc, JsonNode node) {
        if (node.isTextual()) {
            EventId id = ContentLoader.at(file, loc, () -> new EventId(node.textValue()));
            return new EventCondition.EventFiredCheck(id, OptionalInt.empty());
        }
        YamlTree.checkKeys(file, loc, node, Set.of("id", "within_years"));
        String rawId = YamlTree.requireStringField(file, loc, node, "id");
        EventId id = ContentLoader.at(file, YamlTree.join(loc, "id"), () -> new EventId(rawId));
        OptionalInt within = OptionalInt.empty();
        JsonNode withinNode = node.get("within_years");
        if (withinNode != null && !withinNode.isNull()) {
            within = OptionalInt.of(YamlTree.requireInt(file, YamlTree.join(loc, "within_years"), withinNode));
        }
        OptionalInt finalWithin = within;
        return ContentLoader.at(file, loc, () -> new EventCondition.EventFiredCheck(id, finalWithin));
    }

    private static List<EffectDef> parseEffects(String file, String loc, JsonNode node) {
        if (node == null || node.isNull()) {
            return List.of();
        }
        String fieldLoc = YamlTree.join(loc, "effects");
        YamlTree.requireArray(file, fieldLoc, node);
        List<EffectDef> effects = new ArrayList<>(node.size());
        for (int i = 0; i < node.size(); i++) {
            effects.add(parseEffect(file, fieldLoc + "[" + i + "]", node.get(i)));
        }
        return effects;
    }

    private static EffectDef parseEffect(String file, String loc, JsonNode node) {
        Map.Entry<String, JsonNode> entry = YamlTree.singleEntry(file, loc, node);
        String key = entry.getKey();
        JsonNode val = entry.getValue();
        String childLoc = YamlTree.join(loc, key);
        return switch (key) {
            case "add_tag" ->
                ContentLoader.at(
                        file, childLoc, () -> new EffectDef.AddTag(YamlTree.requireString(file, childLoc, val)));
            case "remove_tag" ->
                ContentLoader.at(
                        file, childLoc, () -> new EffectDef.RemoveTag(YamlTree.requireString(file, childLoc, val)));
            case "set_flag" ->
                ContentLoader.at(
                        file, childLoc, () -> new EffectDef.SetFlag(YamlTree.requireString(file, childLoc, val)));
            case "clear_flag" ->
                ContentLoader.at(
                        file, childLoc, () -> new EffectDef.ClearFlag(YamlTree.requireString(file, childLoc, val)));
            case "set_world_flag" ->
                ContentLoader.at(
                        file, childLoc, () -> new EffectDef.SetWorldFlag(YamlTree.requireString(file, childLoc, val)));
            case "clear_world_flag" ->
                ContentLoader.at(
                        file,
                        childLoc,
                        () -> new EffectDef.ClearWorldFlag(YamlTree.requireString(file, childLoc, val)));
            case "change_counter" -> {
                Map.Entry<String, JsonNode> cEntry = YamlTree.singleEntry(file, childLoc, val);
                String cLoc = YamlTree.join(childLoc, cEntry.getKey());
                long delta = YamlTree.requireLong(file, cLoc, cEntry.getValue());
                yield ContentLoader.at(file, cLoc, () -> new EffectDef.ChangeCounter(cEntry.getKey(), delta));
            }
            case "change_world_counter" -> {
                Map.Entry<String, JsonNode> cEntry = YamlTree.singleEntry(file, childLoc, val);
                String cLoc = YamlTree.join(childLoc, cEntry.getKey());
                long delta = YamlTree.requireLong(file, cLoc, cEntry.getValue());
                yield ContentLoader.at(file, cLoc, () -> new EffectDef.ChangeWorldCounter(cEntry.getKey(), delta));
            }
            case "add_modifier" -> parseModifierEffect(file, childLoc, val, false);
            case "global_modifier" -> parseModifierEffect(file, childLoc, val, true);
            case "change_stat" -> {
                Map.Entry<String, JsonNode> sEntry = YamlTree.singleEntry(file, childLoc, val);
                String sLoc = YamlTree.join(childLoc, sEntry.getKey());
                Stat stat = YamlTree.parseStat(file, sLoc, sEntry.getKey());
                long delta = YamlTree.requireLong(file, sLoc, sEntry.getValue());
                yield ContentLoader.at(file, sLoc, () -> new EffectDef.ChangeStat(stat, delta));
            }
            case "fate_tokens" -> {
                int delta = YamlTree.requireInt(file, childLoc, val);
                yield ContentLoader.at(file, childLoc, () -> new EffectDef.ChangeFateTokens(delta));
            }
            case "queue_event" -> {
                YamlTree.checkKeys(file, childLoc, val, Set.of("id", "delay", "scope"));
                String rawId = YamlTree.requireStringField(file, childLoc, val, "id");
                EventId target = ContentLoader.at(file, YamlTree.join(childLoc, "id"), () -> new EventId(rawId));
                CountRange delay = parseDelay(
                        file, YamlTree.join(childLoc, "delay"), YamlTree.requireField(file, childLoc, val, "delay"));
                Optional<VarRef> scope = parseOptionalVarRef(file, childLoc, val, "scope");
                yield new EffectDef.QueueEvent(target, delay, scope);
            }
            case "trigger_event" -> {
                if (val.isTextual()) {
                    EventId target = ContentLoader.at(file, childLoc, () -> new EventId(val.textValue()));
                    yield new EffectDef.TriggerEvent(target, Optional.empty());
                }
                YamlTree.checkKeys(file, childLoc, val, Set.of("id", "scope"));
                String rawId = YamlTree.requireStringField(file, childLoc, val, "id");
                EventId target = ContentLoader.at(file, YamlTree.join(childLoc, "id"), () -> new EventId(rawId));
                Optional<VarRef> scope = parseOptionalVarRef(file, childLoc, val, "scope");
                yield new EffectDef.TriggerEvent(target, scope);
            }
            case "every_country" -> {
                YamlTree.checkKeys(file, childLoc, val, Set.of("where", "effects"));
                Optional<EventCondition> where = Optional.empty();
                JsonNode whereNode = val.get("where");
                if (whereNode != null && !whereNode.isNull()) {
                    where = Optional.of(parseConditions(file, YamlTree.join(childLoc, "where"), whereNode));
                }
                List<EffectDef> inner =
                        parseEffects(file, childLoc, YamlTree.requireField(file, childLoc, val, "effects"));
                Optional<EventCondition> finalWhere = where;
                yield ContentLoader.at(file, childLoc, () -> new EffectDef.EveryCountry(finalWhere, inner));
            }
            case "every_province" -> {
                YamlTree.checkKeys(file, childLoc, val, Set.of("where", "effects"));
                Optional<EventCondition> where = Optional.empty();
                JsonNode whereNode = val.get("where");
                if (whereNode != null && !whereNode.isNull()) {
                    where = Optional.of(parseConditions(file, YamlTree.join(childLoc, "where"), whereNode));
                }
                List<EffectDef> inner =
                        parseEffects(file, childLoc, YamlTree.requireField(file, childLoc, val, "effects"));
                Optional<EventCondition> finalWhere = where;
                yield ContentLoader.at(file, childLoc, () -> new EffectDef.EveryProvince(finalWhere, inner));
            }
            default -> throw YamlTree.malformed(file, childLoc, "unknown effect: " + key);
        };
    }

    private static EffectDef parseModifierEffect(String file, String loc, JsonNode node, boolean global) {
        YamlTree.checkKeys(file, loc, node, Set.of("target", "value", "duration"));
        String rawTarget = YamlTree.requireStringField(file, loc, node, "target");
        int value = YamlTree.requireIntField(file, loc, node, "value");
        int duration = YamlTree.optionalIntField(file, loc, node, "duration", 0);
        return ContentLoader.at(file, loc, () -> {
            ModifierDef mod = new ModifierDef(ModifierTargets.parse(rawTarget), value);
            return global ? new EffectDef.GlobalModifier(mod, duration) : new EffectDef.AddModifier(mod, duration);
        });
    }

    private static CountRange parseDelay(String file, String loc, JsonNode node) {
        if (node.isIntegralNumber()) {
            int years = YamlTree.requireInt(file, loc, node);
            return ContentLoader.at(file, loc, () -> new CountRange(years, years));
        }
        YamlTree.checkKeys(file, loc, node, Set.of("from", "to"));
        int from = YamlTree.requireIntField(file, loc, node, "from");
        int to = YamlTree.requireIntField(file, loc, node, "to");
        return ContentLoader.at(file, loc, () -> new CountRange(from, to));
    }

    private static Optional<VarRef> parseOptionalVarRef(String file, String loc, JsonNode object, String key) {
        String raw = YamlTree.optionalStringField(file, loc, object, key);
        if (raw == null) {
            return Optional.empty();
        }
        String fieldLoc = YamlTree.join(loc, key);
        return Optional.of(ContentLoader.at(file, fieldLoc, () -> VarRef.parse(key, raw)));
    }

    private static EventWheelDef parseWheel(String file, String loc, JsonNode node) {
        YamlTree.checkKeys(file, loc, node, WHEEL_KEYS);
        String rawId = YamlTree.requireStringField(file, loc, node, "id");
        EventWheelId id = ContentLoader.at(file, YamlTree.join(loc, "id"), () -> new EventWheelId(rawId));

        List<WheelAdvantageDef> advantage = new ArrayList<>();
        JsonNode advNode = node.get("advantage");
        if (advNode != null && !advNode.isNull()) {
            String advLoc = YamlTree.join(loc, "advantage");
            YamlTree.requireArray(file, advLoc, advNode);
            for (int i = 0; i < advNode.size(); i++) {
                advantage.add(parseAdvantage(file, advLoc + "[" + i + "]", advNode.get(i)));
            }
        }

        JsonNode sectorsNode = YamlTree.requireField(file, loc, node, "sectors");
        String secLoc = YamlTree.join(loc, "sectors");
        YamlTree.requireArray(file, secLoc, sectorsNode);
        List<EventWheelSectorDef> sectors = new ArrayList<>(sectorsNode.size());
        for (int i = 0; i < sectorsNode.size(); i++) {
            String itemLoc = secLoc + "[" + i + "]";
            JsonNode sNode = sectorsNode.get(i);
            YamlTree.checkKeys(file, itemLoc, sNode, SECTOR_KEYS);
            String sId = YamlTree.requireStringField(file, itemLoc, sNode, "id");
            String rawTier = YamlTree.requireStringField(file, itemLoc, sNode, "tier");
            OutcomeTier tier = ContentLoader.at(
                    file,
                    YamlTree.join(itemLoc, "tier"),
                    () -> ContentKeys.parse("tier", OutcomeTier.values(), OutcomeTier::key, rawTier));
            int weight = YamlTree.requireIntField(file, itemLoc, sNode, "weight");
            int quality = YamlTree.requireIntField(file, itemLoc, sNode, "quality");
            List<EffectDef> effects = parseEffects(file, itemLoc, sNode.get("effects"));
            sectors.add(ContentLoader.at(
                    file, itemLoc, () -> new EventWheelSectorDef(sId, tier, weight, quality, effects)));
        }

        return ContentLoader.at(file, loc, () -> new EventWheelDef(id, advantage, sectors));
    }

    private static WheelAdvantageDef parseAdvantage(String file, String loc, JsonNode node) {
        YamlTree.requireObject(file, loc, node);
        if (node.has("stat")) {
            YamlTree.checkKeys(file, loc, node, Set.of("stat", "per", "value"));
            String rawStat = YamlTree.requireStringField(file, loc, node, "stat");
            Stat stat = YamlTree.parseStat(file, YamlTree.join(loc, "stat"), rawStat);
            int per = YamlTree.requireIntField(file, loc, node, "per");
            int value = YamlTree.requireIntField(file, loc, node, "value");
            return ContentLoader.at(file, loc, () -> new WheelAdvantageDef.ByStat(stat, per, value));
        }
        if (node.has("has_tag")) {
            YamlTree.checkKeys(file, loc, node, Set.of("has_tag", "value"));
            String tag = YamlTree.requireStringField(file, loc, node, "has_tag");
            int value = YamlTree.requireIntField(file, loc, node, "value");
            return ContentLoader.at(file, loc, () -> new WheelAdvantageDef.ByTag(tag, value));
        }
        throw YamlTree.malformed(file, loc, "expected advantage with \"stat\" or \"has_tag\"");
    }
}
