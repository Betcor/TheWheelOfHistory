package kolo.tools.sim;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import kolo.engine.content.ContentPack;
import kolo.engine.content.IdeologyDef;
import kolo.engine.content.IdeologyId;
import kolo.engine.content.SubIdeologyDef;
import kolo.engine.content.SubIdeologyId;
import kolo.engine.content.event.EffectDef;
import kolo.engine.content.event.EventChoiceDef;
import kolo.engine.content.event.EventCondition;
import kolo.engine.content.event.EventContent;
import kolo.engine.content.event.EventDef;
import kolo.engine.content.event.EventId;
import kolo.engine.content.event.EventTrigger;
import kolo.engine.content.event.EventWheelDef;
import kolo.engine.content.event.EventWheelId;
import kolo.engine.content.event.EventWheelSectorDef;
import kolo.engine.content.event.LongRange;
import kolo.engine.state.NuclearStatus;
import kolo.engine.state.Stat;
import kolo.engine.state.TechBranch;

/**
 * Статичний лінтер подій ({@code events --check}, ADR 0018, {@code docs/EVENTS.md §10–11}).
 *
 * <p>Базова валідність (схема YAML, посилання, змінні, області) вже перевірена при завантаженні {@link ContentPack}.
 * Лінтер додатково знаходить:
 *
 * <ul>
 *   <li>недосяжні події з {@code trigger: queued} (ніким не викликані або замкнені в ізольованому циклі);
 *   <li>виклики застарілих ({@code deprecated: true}) подій з активних;
 *   <li>суперечливі умови подій і варіантів вибору, які ніколи не виконуються;
 *   <li>прапорці й лічильники (локальні та світові), які читають, але ніколи не встановлюють, або навпаки;
 *   <li>невикористані колеса наслідків, цикли {@code trigger_event}, надзвичайні події без знамення та надто довгі
 *       заголовки чи тексти варіантів ({@code docs/EVENTS.md §7–8}).
 * </ul>
 */
final class EventLinter {

    static final int MAX_TITLE_LENGTH = 60;
    static final int MAX_CHOICE_TEXT_LENGTH = 60;

    enum Severity {
        ERROR,
        WARNING
    }

    enum Code {
        UNREACHABLE_EVENT,
        CALLS_DEPRECATED_EVENT,
        UNSATISFIABLE_CONDITION,
        FLAG_NEVER_SET,
        FLAG_NEVER_READ,
        WORLD_FLAG_NEVER_SET,
        WORLD_FLAG_NEVER_READ,
        COUNTER_NEVER_MODIFIED,
        COUNTER_NEVER_READ,
        WORLD_COUNTER_NEVER_MODIFIED,
        WORLD_COUNTER_NEVER_READ,
        UNUSED_WHEEL,
        TRIGGER_CYCLE,
        EXTRAORDINARY_WITHOUT_OMEN,
        TITLE_TOO_LONG,
        CHOICE_TEXT_TOO_LONG
    }

    record Issue(Severity severity, Code code, String location, String message) {
        Issue {
            Objects.requireNonNull(severity, "severity");
            Objects.requireNonNull(code, "code");
            Objects.requireNonNull(location, "location");
            Objects.requireNonNull(message, "message");
        }
    }

    record Report(
            String contentHash,
            int totalEvents,
            int activeEvents,
            int deprecatedEvents,
            int wheels,
            int countryTemplates,
            List<Issue> issues) {

        Report {
            Objects.requireNonNull(contentHash, "contentHash");
            issues = List.copyOf(Objects.requireNonNull(issues, "issues"));
        }

        List<Issue> errors() {
            return issues.stream().filter(i -> i.severity() == Severity.ERROR).toList();
        }

        List<Issue> warnings() {
            return issues.stream().filter(i -> i.severity() == Severity.WARNING).toList();
        }

        boolean hasErrors() {
            return issues.stream().anyMatch(i -> i.severity() == Severity.ERROR);
        }

        List<String> render() {
            List<String> lines = new ArrayList<>();
            lines.add(SimText.text(
                    "events.check.header", activeEvents, deprecatedEvents, wheels, countryTemplates, contentHash));
            for (Issue issue : issues) {
                String levelKey =
                        issue.severity() == Severity.ERROR ? "events.check.level.error" : "events.check.level.warning";
                lines.add(
                        SimText.text("events.check.issue", SimText.text(levelKey), issue.location(), issue.message()));
            }
            int errorCount = errors().size();
            int warningCount = warnings().size();
            if (errorCount == 0 && warningCount == 0) {
                lines.add(SimText.text("events.check.ok"));
            } else {
                lines.add(SimText.text("events.check.summary", errorCount, warningCount));
            }
            return lines;
        }
    }

    private EventLinter() {}

    static Report check(ContentPack pack) {
        Objects.requireNonNull(pack, "pack");
        EventContent events = pack.events();
        Map<SubIdeologyId, IdeologyId> subToIdeology = indexSubIdeologies(pack);

        List<EventDef> active =
                events.events().values().stream().filter(e -> !e.deprecated()).toList();
        int deprecatedCount = events.events().size() - active.size();

        List<Issue> issues = new ArrayList<>();
        TreeMap<EventId, TreeSet<EventId>> callGraph = new TreeMap<>();
        TreeMap<EventId, TreeSet<EventId>> triggerGraph = new TreeMap<>();
        TreeSet<EventWheelId> usedWheels = new TreeSet<>();

        TreeMap<String, String> setFlags = new TreeMap<>();
        TreeMap<String, String> readFlags = new TreeMap<>();
        TreeMap<String, String> setWorldFlags = new TreeMap<>();
        TreeMap<String, String> readWorldFlags = new TreeMap<>();
        TreeMap<String, String> modifiedCounters = new TreeMap<>();
        TreeMap<String, String> readCounters = new TreeMap<>();
        TreeMap<String, String> modifiedWorldCounters = new TreeMap<>();
        TreeMap<String, String> readWorldCounters = new TreeMap<>();

        for (EventDef event : active) {
            String loc = "event." + event.id();
            callGraph.put(event.id(), new TreeSet<>());
            triggerGraph.put(event.id(), new TreeSet<>());

            // Умови самої події та її варіантів вибору.
            if (event.conditions().isPresent()
                    && isUnsatisfiable(event.conditions().get(), subToIdeology)) {
                issues.add(error(
                        Code.UNSATISFIABLE_CONDITION,
                        loc + ".conditions",
                        SimText.text("events.lint.unsatisfiable_condition")));
            }
            event.conditions()
                    .ifPresent(cond -> collectConditionUsage(
                            cond, loc + ".conditions", readFlags, readWorldFlags, readCounters, readWorldCounters));

            // Заголовок і тексти варіантів.
            if (event.title().template().length() > MAX_TITLE_LENGTH) {
                issues.add(warning(
                        Code.TITLE_TOO_LONG,
                        loc + ".title",
                        SimText.text(
                                "events.lint.title_too_long",
                                event.title().template().length(),
                                MAX_TITLE_LENGTH)));
            }

            boolean hasQueue = collectEffects(
                    event,
                    loc + ".effects",
                    event.effects(),
                    events,
                    callGraph,
                    triggerGraph,
                    setFlags,
                    readFlags,
                    setWorldFlags,
                    readWorldFlags,
                    modifiedCounters,
                    readCounters,
                    modifiedWorldCounters,
                    readWorldCounters,
                    issues);

            if (event.outcomeWheel().isPresent()) {
                EventWheelId wheelId = event.outcomeWheel().get();
                usedWheels.add(wheelId);
                hasQueue |= collectWheelEffects(
                        event,
                        events.wheel(wheelId).orElseThrow(),
                        events,
                        callGraph,
                        triggerGraph,
                        setFlags,
                        readFlags,
                        setWorldFlags,
                        readWorldFlags,
                        modifiedCounters,
                        readCounters,
                        modifiedWorldCounters,
                        readWorldCounters,
                        issues);
            }

            for (EventChoiceDef choice : event.choices()) {
                String cLoc = loc + ".choices." + choice.id();
                if (choice.text().template().length() > MAX_CHOICE_TEXT_LENGTH) {
                    issues.add(warning(
                            Code.CHOICE_TEXT_TOO_LONG,
                            cLoc + ".text",
                            SimText.text(
                                    "events.lint.choice_text_too_long",
                                    choice.text().template().length(),
                                    MAX_CHOICE_TEXT_LENGTH)));
                }
                if (choice.requires().isPresent()) {
                    EventCondition req = choice.requires().get();
                    collectConditionUsage(
                            req, cLoc + ".requires", readFlags, readWorldFlags, readCounters, readWorldCounters);
                    EventCondition combined = event.conditions()
                            .<EventCondition>map(parent -> new EventCondition.All(List.of(parent, req)))
                            .orElse(req);
                    if (isUnsatisfiable(req, subToIdeology) || isUnsatisfiable(combined, subToIdeology)) {
                        issues.add(error(
                                Code.UNSATISFIABLE_CONDITION,
                                cLoc + ".requires",
                                SimText.text("events.lint.unsatisfiable_choice")));
                    }
                }
                hasQueue |= collectEffects(
                        event,
                        cLoc + ".effects",
                        choice.effects(),
                        events,
                        callGraph,
                        triggerGraph,
                        setFlags,
                        readFlags,
                        setWorldFlags,
                        readWorldFlags,
                        modifiedCounters,
                        readCounters,
                        modifiedWorldCounters,
                        readWorldCounters,
                        issues);
                if (choice.outcomeWheel().isPresent()) {
                    EventWheelId wheelId = choice.outcomeWheel().get();
                    usedWheels.add(wheelId);
                    hasQueue |= collectWheelEffects(
                            event,
                            events.wheel(wheelId).orElseThrow(),
                            events,
                            callGraph,
                            triggerGraph,
                            setFlags,
                            readFlags,
                            setWorldFlags,
                            readWorldFlags,
                            modifiedCounters,
                            readCounters,
                            modifiedWorldCounters,
                            readWorldCounters,
                            issues);
                }
            }

            if (event.extraordinary() && !(event.trigger() instanceof EventTrigger.Queued) && !hasQueue) {
                issues.add(warning(
                        Code.EXTRAORDINARY_WITHOUT_OMEN, loc, SimText.text("events.lint.extraordinary_without_omen")));
            }
        }

        // Досяжність: BFS від усіх активних кореневих подій (не queued).
        TreeSet<EventId> reachable = new TreeSet<>();
        ArrayDeque<EventId> queue = new ArrayDeque<>();
        for (EventDef event : active) {
            if (!(event.trigger() instanceof EventTrigger.Queued)) {
                reachable.add(event.id());
                queue.add(event.id());
            }
        }
        while (!queue.isEmpty()) {
            EventId current = queue.removeFirst();
            for (EventId target : callGraph.getOrDefault(current, new TreeSet<>())) {
                if (callGraph.containsKey(target) && reachable.add(target)) {
                    queue.addLast(target);
                }
            }
        }
        for (EventDef event : active) {
            if (event.trigger() instanceof EventTrigger.Queued && !reachable.contains(event.id())) {
                issues.add(error(
                        Code.UNREACHABLE_EVENT, "event." + event.id(), SimText.text("events.lint.unreachable_event")));
            }
        }

        // Цикли миттєвих викликів trigger_event.
        checkTriggerCycles(triggerGraph, issues);

        // Прапорці й лічильники: парність запису й читання.
        checkFlagPairs(readFlags, setFlags, Code.FLAG_NEVER_SET, "events.lint.flag_never_set", issues);
        checkFlagPairs(setFlags, readFlags, Code.FLAG_NEVER_READ, "events.lint.flag_never_read", issues);
        checkFlagPairs(
                readWorldFlags, setWorldFlags, Code.WORLD_FLAG_NEVER_SET, "events.lint.world_flag_never_set", issues);
        checkFlagPairs(
                setWorldFlags, readWorldFlags, Code.WORLD_FLAG_NEVER_READ, "events.lint.world_flag_never_read", issues);
        checkFlagPairs(
                readCounters,
                modifiedCounters,
                Code.COUNTER_NEVER_MODIFIED,
                "events.lint.counter_never_modified",
                issues);
        checkFlagPairs(
                modifiedCounters, readCounters, Code.COUNTER_NEVER_READ, "events.lint.counter_never_read", issues);
        checkFlagPairs(
                readWorldCounters,
                modifiedWorldCounters,
                Code.WORLD_COUNTER_NEVER_MODIFIED,
                "events.lint.world_counter_never_modified",
                issues);
        checkFlagPairs(
                modifiedWorldCounters,
                readWorldCounters,
                Code.WORLD_COUNTER_NEVER_READ,
                "events.lint.world_counter_never_read",
                issues);

        // Невикористані колеса наслідків.
        for (EventWheelId wheelId : events.wheels().keySet()) {
            if (!usedWheels.contains(wheelId)) {
                issues.add(warning(
                        Code.UNUSED_WHEEL, "wheel." + wheelId, SimText.text("events.lint.unused_wheel", wheelId)));
            }
        }

        return new Report(
                pack.hash(),
                events.events().size(),
                active.size(),
                deprecatedCount,
                events.wheels().size(),
                events.countryTemplates().size(),
                issues);
    }

    private static boolean collectWheelEffects(
            EventDef owner,
            EventWheelDef wheel,
            EventContent events,
            TreeMap<EventId, TreeSet<EventId>> callGraph,
            TreeMap<EventId, TreeSet<EventId>> triggerGraph,
            TreeMap<String, String> setFlags,
            TreeMap<String, String> readFlags,
            TreeMap<String, String> setWorldFlags,
            TreeMap<String, String> readWorldFlags,
            TreeMap<String, String> modifiedCounters,
            TreeMap<String, String> readCounters,
            TreeMap<String, String> modifiedWorldCounters,
            TreeMap<String, String> readWorldCounters,
            List<Issue> issues) {
        boolean hasQueue = false;
        for (EventWheelSectorDef sector : wheel.sectors()) {
            String sLoc = "wheel." + wheel.id() + ".sectors." + sector.id() + ".effects";
            hasQueue |= collectEffects(
                    owner,
                    sLoc,
                    sector.effects(),
                    events,
                    callGraph,
                    triggerGraph,
                    setFlags,
                    readFlags,
                    setWorldFlags,
                    readWorldFlags,
                    modifiedCounters,
                    readCounters,
                    modifiedWorldCounters,
                    readWorldCounters,
                    issues);
        }
        return hasQueue;
    }

    private static boolean collectEffects(
            EventDef owner,
            String loc,
            List<EffectDef> effects,
            EventContent events,
            TreeMap<EventId, TreeSet<EventId>> callGraph,
            TreeMap<EventId, TreeSet<EventId>> triggerGraph,
            TreeMap<String, String> setFlags,
            TreeMap<String, String> readFlags,
            TreeMap<String, String> setWorldFlags,
            TreeMap<String, String> readWorldFlags,
            TreeMap<String, String> modifiedCounters,
            TreeMap<String, String> readCounters,
            TreeMap<String, String> modifiedWorldCounters,
            TreeMap<String, String> readWorldCounters,
            List<Issue> issues) {
        boolean hasQueue = false;
        for (EffectDef effect : effects) {
            switch (effect) {
                case EffectDef.SetFlag(String flag) -> setFlags.putIfAbsent(flag, loc);
                case EffectDef.ClearFlag(String flag) -> readFlags.putIfAbsent(flag, loc);
                case EffectDef.SetWorldFlag(String flag) -> setWorldFlags.putIfAbsent(flag, loc);
                case EffectDef.ClearWorldFlag(String flag) -> readWorldFlags.putIfAbsent(flag, loc);
                case EffectDef.ChangeCounter(String counter, long ignored) ->
                    modifiedCounters.putIfAbsent(counter, loc);
                case EffectDef.ChangeWorldCounter(String counter, long ignored) ->
                    modifiedWorldCounters.putIfAbsent(counter, loc);
                case EffectDef.QueueEvent(EventId target, var ignored1, var ignored2) -> {
                    hasQueue = true;
                    callGraph.get(owner.id()).add(target);
                    checkTargetNotDeprecated(loc, target, events, issues);
                }
                case EffectDef.TriggerEvent(EventId target, var ignored) -> {
                    callGraph.get(owner.id()).add(target);
                    triggerGraph.get(owner.id()).add(target);
                    checkTargetNotDeprecated(loc, target, events, issues);
                }
                case EffectDef.EveryCountry(Optional<EventCondition> where, List<EffectDef> inner) -> {
                    where.ifPresent(cond -> collectConditionUsage(
                            cond,
                            loc + ".every_country.where",
                            readFlags,
                            readWorldFlags,
                            readCounters,
                            readWorldCounters));
                    hasQueue |= collectEffects(
                            owner,
                            loc + ".every_country.effects",
                            inner,
                            events,
                            callGraph,
                            triggerGraph,
                            setFlags,
                            readFlags,
                            setWorldFlags,
                            readWorldFlags,
                            modifiedCounters,
                            readCounters,
                            modifiedWorldCounters,
                            readWorldCounters,
                            issues);
                }
                case EffectDef.EveryProvince(Optional<EventCondition> where, List<EffectDef> inner) -> {
                    where.ifPresent(cond -> collectConditionUsage(
                            cond,
                            loc + ".every_province.where",
                            readFlags,
                            readWorldFlags,
                            readCounters,
                            readWorldCounters));
                    hasQueue |= collectEffects(
                            owner,
                            loc + ".every_province.effects",
                            inner,
                            events,
                            callGraph,
                            triggerGraph,
                            setFlags,
                            readFlags,
                            setWorldFlags,
                            readWorldFlags,
                            modifiedCounters,
                            readCounters,
                            modifiedWorldCounters,
                            readWorldCounters,
                            issues);
                }
                case EffectDef.AddTag ignored -> {}
                case EffectDef.RemoveTag ignored -> {}
                case EffectDef.AddModifier ignored -> {}
                case EffectDef.GlobalModifier ignored -> {}
                case EffectDef.ChangeStat ignored -> {}
                case EffectDef.ChangeFateTokens ignored -> {}
            }
        }
        return hasQueue;
    }

    private static void checkTargetNotDeprecated(String loc, EventId target, EventContent events, List<Issue> issues) {
        if (events.event(target).map(EventDef::deprecated).orElse(false)) {
            issues.add(error(Code.CALLS_DEPRECATED_EVENT, loc, SimText.text("events.lint.calls_deprecated", target)));
        }
    }

    private static void collectConditionUsage(
            EventCondition cond,
            String loc,
            TreeMap<String, String> readFlags,
            TreeMap<String, String> readWorldFlags,
            TreeMap<String, String> readCounters,
            TreeMap<String, String> readWorldCounters) {
        switch (cond) {
            case EventCondition.FlagCheck(String flag) -> readFlags.putIfAbsent(flag, loc);
            case EventCondition.WorldFlagCheck(String flag) -> readWorldFlags.putIfAbsent(flag, loc);
            case EventCondition.CounterCheck(String counter, var ignored) -> readCounters.putIfAbsent(counter, loc);
            case EventCondition.WorldCounterCheck(String counter, var ignored) ->
                readWorldCounters.putIfAbsent(counter, loc);
            case EventCondition.All(List<EventCondition> list) ->
                list.forEach(
                        c -> collectConditionUsage(c, loc, readFlags, readWorldFlags, readCounters, readWorldCounters));
            case EventCondition.Any(List<EventCondition> list) ->
                list.forEach(
                        c -> collectConditionUsage(c, loc, readFlags, readWorldFlags, readCounters, readWorldCounters));
            case EventCondition.Not(EventCondition inner) ->
                collectConditionUsage(inner, loc, readFlags, readWorldFlags, readCounters, readWorldCounters);
            case EventCondition.AnyCountry(EventCondition inner) ->
                collectConditionUsage(inner, loc, readFlags, readWorldFlags, readCounters, readWorldCounters);
            case EventCondition.AllCountries(EventCondition inner) ->
                collectConditionUsage(inner, loc, readFlags, readWorldFlags, readCounters, readWorldCounters);
            case EventCondition.CountCountries(EventCondition where, var ignored) ->
                collectConditionUsage(where, loc, readFlags, readWorldFlags, readCounters, readWorldCounters);
            case EventCondition.AnyNeighbor(EventCondition inner) ->
                collectConditionUsage(inner, loc, readFlags, readWorldFlags, readCounters, readWorldCounters);
            case EventCondition.AnyProvince(EventCondition inner) ->
                collectConditionUsage(inner, loc, readFlags, readWorldFlags, readCounters, readWorldCounters);
            case EventCondition.AnyReligion(EventCondition inner) ->
                collectConditionUsage(inner, loc, readFlags, readWorldFlags, readCounters, readWorldCounters);
            case EventCondition.InScope(var ignored, EventCondition inner) ->
                collectConditionUsage(inner, loc, readFlags, readWorldFlags, readCounters, readWorldCounters);
            default -> {}
        }
    }

    private static void checkFlagPairs(
            TreeMap<String, String> checked,
            TreeMap<String, String> counterparts,
            Code code,
            String messageKey,
            List<Issue> issues) {
        for (Map.Entry<String, String> entry : checked.entrySet()) {
            if (!counterparts.containsKey(entry.getKey())) {
                issues.add(error(code, entry.getValue(), SimText.text(messageKey, entry.getKey())));
            }
        }
    }

    private static void checkTriggerCycles(TreeMap<EventId, TreeSet<EventId>> graph, List<Issue> issues) {
        TreeSet<EventId> visited = new TreeSet<>();
        TreeSet<EventId> inStack = new TreeSet<>();
        TreeSet<EventId> reported = new TreeSet<>();
        for (EventId start : graph.keySet()) {
            if (!visited.contains(start)) {
                dfsCycle(start, graph, visited, inStack, reported, issues);
            }
        }
    }

    private static void dfsCycle(
            EventId node,
            TreeMap<EventId, TreeSet<EventId>> graph,
            TreeSet<EventId> visited,
            TreeSet<EventId> inStack,
            TreeSet<EventId> reported,
            List<Issue> issues) {
        visited.add(node);
        inStack.add(node);
        for (EventId next : graph.getOrDefault(node, new TreeSet<>())) {
            if (!graph.containsKey(next)) {
                continue;
            }
            if (inStack.contains(next)) {
                if (reported.add(next)) {
                    issues.add(warning(
                            Code.TRIGGER_CYCLE,
                            "event." + next,
                            SimText.text("events.lint.trigger_cycle", node, next)));
                }
            } else if (!visited.contains(next)) {
                dfsCycle(next, graph, visited, inStack, reported, issues);
            }
        }
        inStack.remove(node);
    }

    // ---- Статична перевірка суперечностей в умовах ----

    static boolean isUnsatisfiable(EventCondition condition, Map<SubIdeologyId, IdeologyId> subToIdeology) {
        return switch (condition) {
            case EventCondition.All all -> isConjunctionUnsatisfiable(all, subToIdeology);
            case EventCondition.Any(List<EventCondition> branches) ->
                branches.stream().allMatch(b -> isUnsatisfiable(b, subToIdeology));
            case EventCondition.Not ignored -> false;
            case EventCondition.AnyCountry(EventCondition inner) -> isUnsatisfiable(inner, subToIdeology);
            case EventCondition.AllCountries(EventCondition inner) -> isUnsatisfiable(inner, subToIdeology);
            case EventCondition.CountCountries(EventCondition where, LongRange count) ->
                !count.matches(0) && isUnsatisfiable(where, subToIdeology);
            case EventCondition.AnyNeighbor(EventCondition inner) -> isUnsatisfiable(inner, subToIdeology);
            case EventCondition.AnyProvince(EventCondition inner) -> isUnsatisfiable(inner, subToIdeology);
            case EventCondition.AnyReligion(EventCondition inner) -> isUnsatisfiable(inner, subToIdeology);
            case EventCondition.InScope(var ignored, EventCondition inner) -> isUnsatisfiable(inner, subToIdeology);
            default -> false;
        };
    }

    private static boolean isConjunctionUnsatisfiable(
            EventCondition.All root, Map<SubIdeologyId, IdeologyId> subToIdeology) {
        List<EventCondition> flat = new ArrayList<>();
        flattenAll(root, flat);

        for (EventCondition child : flat) {
            if (isUnsatisfiable(child, subToIdeology)) {
                return true;
            }
        }

        TreeSet<String> requiredTags = new TreeSet<>();
        TreeSet<String> forbiddenTags = new TreeSet<>();
        List<List<String>> anyTagGroups = new ArrayList<>();
        TreeSet<String> requiredFlags = new TreeSet<>();
        TreeSet<String> forbiddenFlags = new TreeSet<>();
        TreeSet<String> requiredWorldFlags = new TreeSet<>();
        TreeSet<String> forbiddenWorldFlags = new TreeSet<>();

        Boolean secular = null;
        boolean requiresReligion = false;
        Boolean isPlayer = null;
        Set<IdeologyId> allowedIdeologies = null;
        TreeSet<IdeologyId> forbiddenIdeologies = new TreeSet<>();
        Set<SubIdeologyId> allowedSubIdeologies = null;
        TreeSet<SubIdeologyId> forbiddenSubIdeologies = new TreeSet<>();
        Set<NuclearStatus> allowedNuclear = null;
        TreeSet<NuclearStatus> forbiddenNuclear = new TreeSet<>();
        Bounds yearBounds = Bounds.UNBOUNDED;
        Bounds turnBounds = Bounds.UNBOUNDED;
        EnumMap<Stat, Bounds> statBounds = new EnumMap<>(Stat.class);
        EnumMap<TechBranch, Bounds> devBounds = new EnumMap<>(TechBranch.class);
        TreeMap<String, Bounds> counterBounds = new TreeMap<>();
        TreeMap<String, Bounds> worldCounterBounds = new TreeMap<>();

        for (EventCondition c : flat) {
            switch (c) {
                case EventCondition.HasTag(String tag) -> requiredTags.add(tag);
                case EventCondition.LacksTag(String tag) -> forbiddenTags.add(tag);
                case EventCondition.HasAnyTag(List<String> tags) -> anyTagGroups.add(tags);
                case EventCondition.FlagCheck(String flag) -> requiredFlags.add(flag);
                case EventCondition.WorldFlagCheck(String flag) -> requiredWorldFlags.add(flag);
                case EventCondition.SecularCheck(boolean value) -> {
                    if (secular != null && secular != value) {
                        return true;
                    }
                    secular = value;
                }
                case EventCondition.ReligionRefCheck ignored -> requiresReligion = true;
                case EventCondition.ReligionAspectCheck ignored -> requiresReligion = true;
                case EventCondition.ReligionDogmaCheck ignored -> requiresReligion = true;
                case EventCondition.ControlCheck(boolean player) -> {
                    if (isPlayer != null && isPlayer != player) {
                        return true;
                    }
                    isPlayer = player;
                }
                case EventCondition.IdeologyCheck(List<IdeologyId> ids) -> {
                    allowedIdeologies = intersect(allowedIdeologies, ids);
                    if (allowedIdeologies.isEmpty()) {
                        return true;
                    }
                }
                case EventCondition.SubIdeologyCheck(List<SubIdeologyId> ids) -> {
                    allowedSubIdeologies = intersect(allowedSubIdeologies, ids);
                    if (allowedSubIdeologies.isEmpty()) {
                        return true;
                    }
                }
                case EventCondition.NuclearCheck(List<NuclearStatus> statuses) -> {
                    allowedNuclear = intersect(allowedNuclear, statuses);
                    if (allowedNuclear.isEmpty()) {
                        return true;
                    }
                }
                case EventCondition.YearCheck(LongRange range) -> {
                    yearBounds = yearBounds.intersect(range);
                    if (yearBounds.isEmpty()) {
                        return true;
                    }
                }
                case EventCondition.TurnCheck(LongRange range) -> {
                    turnBounds = turnBounds.intersect(range);
                    if (turnBounds.isEmpty()) {
                        return true;
                    }
                }
                case EventCondition.StatCheck(Stat stat, LongRange range) -> {
                    Bounds next =
                            statBounds.getOrDefault(stat, Bounds.UNBOUNDED).intersect(range);
                    if (next.isEmpty()) {
                        return true;
                    }
                    statBounds.put(stat, next);
                }
                case EventCondition.DevelopmentCheck(TechBranch branch, LongRange range) -> {
                    Bounds next =
                            devBounds.getOrDefault(branch, Bounds.UNBOUNDED).intersect(range);
                    if (next.isEmpty()) {
                        return true;
                    }
                    devBounds.put(branch, next);
                }
                case EventCondition.CounterCheck(String counter, LongRange range) -> {
                    Bounds next = counterBounds
                            .getOrDefault(counter, Bounds.UNBOUNDED)
                            .intersect(range);
                    if (next.isEmpty()) {
                        return true;
                    }
                    counterBounds.put(counter, next);
                }
                case EventCondition.WorldCounterCheck(String counter, LongRange range) -> {
                    Bounds next = worldCounterBounds
                            .getOrDefault(counter, Bounds.UNBOUNDED)
                            .intersect(range);
                    if (next.isEmpty()) {
                        return true;
                    }
                    worldCounterBounds.put(counter, next);
                }
                case EventCondition.Not(EventCondition inner) -> {
                    switch (inner) {
                        case EventCondition.HasTag(String tag) -> forbiddenTags.add(tag);
                        case EventCondition.LacksTag(String tag) -> requiredTags.add(tag);
                        case EventCondition.HasAnyTag(List<String> tags) -> forbiddenTags.addAll(tags);
                        case EventCondition.FlagCheck(String flag) -> forbiddenFlags.add(flag);
                        case EventCondition.WorldFlagCheck(String flag) -> forbiddenWorldFlags.add(flag);
                        case EventCondition.SecularCheck(boolean value) -> {
                            boolean expected = !value;
                            if (secular != null && secular != expected) {
                                return true;
                            }
                            secular = expected;
                        }
                        case EventCondition.ControlCheck(boolean player) -> {
                            boolean expected = !player;
                            if (isPlayer != null && isPlayer != expected) {
                                return true;
                            }
                            isPlayer = expected;
                        }
                        case EventCondition.IdeologyCheck(List<IdeologyId> ids) -> forbiddenIdeologies.addAll(ids);
                        case EventCondition.SubIdeologyCheck(List<SubIdeologyId> ids) ->
                            forbiddenSubIdeologies.addAll(ids);
                        case EventCondition.NuclearCheck(List<NuclearStatus> statuses) ->
                            forbiddenNuclear.addAll(statuses);
                        default -> {}
                    }
                }
                default -> {}
            }
        }

        // Перетин обов'язкових і заборонених міток/прапорців.
        for (String tag : requiredTags) {
            if (forbiddenTags.contains(tag)) {
                return true;
            }
        }
        for (List<String> group : anyTagGroups) {
            if (forbiddenTags.containsAll(group)) {
                return true;
            }
        }
        for (String flag : requiredFlags) {
            if (forbiddenFlags.contains(flag)) {
                return true;
            }
        }
        for (String flag : requiredWorldFlags) {
            if (forbiddenWorldFlags.contains(flag)) {
                return true;
            }
        }

        // Світська держава не має державної релігії, аспектів чи догматів.
        if (Boolean.TRUE.equals(secular) && requiresReligion) {
            return true;
        }

        // Заборонені ідеології, підкласифікації та ядерні статуси.
        if (allowedIdeologies != null) {
            allowedIdeologies.removeAll(forbiddenIdeologies);
            if (allowedIdeologies.isEmpty()) {
                return true;
            }
        }
        if (allowedSubIdeologies != null) {
            allowedSubIdeologies.removeAll(forbiddenSubIdeologies);
            if (allowedSubIdeologies.isEmpty()) {
                return true;
            }
        }
        if (allowedNuclear != null) {
            allowedNuclear.removeAll(forbiddenNuclear);
            if (allowedNuclear.isEmpty()) {
                return true;
            }
        }

        // Сумісність ідеології та підкласифікації.
        if (allowedIdeologies != null && allowedSubIdeologies != null) {
            boolean anyMatch = false;
            for (SubIdeologyId sub : allowedSubIdeologies) {
                IdeologyId parent = subToIdeology.get(sub);
                if (parent != null && allowedIdeologies.contains(parent)) {
                    anyMatch = true;
                    break;
                }
            }
            if (!anyMatch) {
                return true;
            }
        }

        // Сумісність року й ходу (year = 1970 + turn).
        if (!yearBounds.isUnbounded() && !turnBounds.isUnbounded()) {
            long minYear =
                    turnBounds.min == Long.MIN_VALUE ? Long.MIN_VALUE : turnBounds.min + EventCondition.START_YEAR;
            long maxYear =
                    turnBounds.max == Long.MAX_VALUE ? Long.MAX_VALUE : turnBounds.max + EventCondition.START_YEAR;
            if (yearBounds.intersect(new Bounds(minYear, maxYear)).isEmpty()) {
                return true;
            }
        }

        return false;
    }

    private static void flattenAll(EventCondition condition, List<EventCondition> out) {
        if (condition instanceof EventCondition.All(List<EventCondition> children)) {
            for (EventCondition child : children) {
                flattenAll(child, out);
            }
        } else {
            out.add(condition);
        }
    }

    private static <T extends Comparable<T>> Set<T> intersect(Set<T> current, List<T> next) {
        TreeSet<T> result = current == null ? new TreeSet<>(next) : new TreeSet<>(current);
        if (current != null) {
            result.retainAll(next);
        }
        return result;
    }

    private static Map<SubIdeologyId, IdeologyId> indexSubIdeologies(ContentPack pack) {
        TreeMap<SubIdeologyId, IdeologyId> index = new TreeMap<>();
        for (IdeologyDef ideology : pack.ideologies().values()) {
            for (SubIdeologyDef sub : ideology.subIdeologies()) {
                index.put(sub.id(), ideology.id());
            }
        }
        return index;
    }

    private record Bounds(long min, long max) {
        static final Bounds UNBOUNDED = new Bounds(Long.MIN_VALUE, Long.MAX_VALUE);

        Bounds intersect(LongRange range) {
            long nextMin = range.min().isPresent() ? Math.max(min, range.min().getAsLong()) : min;
            long nextMax = range.max().isPresent() ? Math.min(max, range.max().getAsLong()) : max;
            return new Bounds(nextMin, nextMax);
        }

        Bounds intersect(Bounds other) {
            return new Bounds(Math.max(min, other.min), Math.min(max, other.max));
        }

        boolean isEmpty() {
            return min > max;
        }

        boolean isUnbounded() {
            return min == Long.MIN_VALUE && max == Long.MAX_VALUE;
        }
    }

    private static Issue error(Code code, String location, String message) {
        return new Issue(Severity.ERROR, code, location, message);
    }

    private static Issue warning(Code code, String location, String message) {
        return new Issue(Severity.WARNING, code, location, message);
    }
}
