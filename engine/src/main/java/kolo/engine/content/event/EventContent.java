package kolo.engine.content.event;

import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.SortedMap;
import java.util.SortedSet;
import java.util.TreeMap;
import java.util.TreeSet;
import kolo.engine.content.AspectId;
import kolo.engine.content.DogmaId;
import kolo.engine.content.IdeologyId;
import kolo.engine.content.StateFormId;
import kolo.engine.content.SubIdeologyId;
import kolo.engine.error.ErrorCode;
import kolo.engine.error.ErrorDetails;
import kolo.engine.error.ValidationException;

/**
 * Усі події, колеса наслідків і шаблони держав пакета контенту, перевірені між собою (ADR 0018).
 *
 * <p>Перевіряє унікальність id, посилання на події й колеса, відсутність миттєвого самовиклику, поширення й типи
 * змінних ({@code $var.prop}, {@code {var.genitive}}) та сумісність умов і ефектів з областю дії. Зовнішні посилання
 * (ідеології, релігійні аспекти/догмати, мітки, форми державності) перевіряє {@link kolo.engine.content.ContentPack}.
 */
public final class EventContent {

    public static final EventContent EMPTY = new EventContent(List.of(), List.of(), List.of());

    private final SortedMap<EventId, EventDef> events;
    private final SortedMap<EventWheelId, EventWheelDef> wheels;
    private final SortedMap<CountryTemplateId, CountryTemplateDef> countryTemplates;
    private final SortedMap<EventId, SortedMap<String, VarType>> resolvedVariables;

    public EventContent(List<EventDef> events, List<EventWheelDef> wheels, List<CountryTemplateDef> countryTemplates) {
        Objects.requireNonNull(events, "events");
        Objects.requireNonNull(wheels, "wheels");
        Objects.requireNonNull(countryTemplates, "countryTemplates");

        TreeMap<EventId, EventDef> eventMap = new TreeMap<>();
        for (EventDef event : events) {
            Objects.requireNonNull(event, "event");
            if (eventMap.putIfAbsent(event.id(), event) != null) {
                throw new ValidationException(
                        ErrorCode.DUPLICATE_ID, ErrorDetails.of("field", "event.id", "value", event.id()));
            }
        }
        TreeMap<EventWheelId, EventWheelDef> wheelMap = new TreeMap<>();
        for (EventWheelDef wheel : wheels) {
            Objects.requireNonNull(wheel, "wheel");
            if (wheelMap.putIfAbsent(wheel.id(), wheel) != null) {
                throw new ValidationException(
                        ErrorCode.DUPLICATE_ID, ErrorDetails.of("field", "event_wheel.id", "value", wheel.id()));
            }
        }
        TreeMap<CountryTemplateId, CountryTemplateDef> templateMap = new TreeMap<>();
        for (CountryTemplateDef template : countryTemplates) {
            Objects.requireNonNull(template, "countryTemplate");
            if (templateMap.putIfAbsent(template.id(), template) != null) {
                throw new ValidationException(
                        ErrorCode.DUPLICATE_ID,
                        ErrorDetails.of("field", "country_template.id", "value", template.id()));
            }
        }

        this.events = Collections.unmodifiableSortedMap(eventMap);
        this.wheels = Collections.unmodifiableSortedMap(wheelMap);
        this.countryTemplates = Collections.unmodifiableSortedMap(templateMap);

        validateReferences();
        this.resolvedVariables = computeVariables();
        validateSemantics();
    }

    public SortedMap<EventId, EventDef> events() {
        return events;
    }

    public Optional<EventDef> event(EventId id) {
        return Optional.ofNullable(events.get(Objects.requireNonNull(id, "id")));
    }

    public SortedMap<EventWheelId, EventWheelDef> wheels() {
        return wheels;
    }

    public Optional<EventWheelDef> wheel(EventWheelId id) {
        return Optional.ofNullable(wheels.get(Objects.requireNonNull(id, "id")));
    }

    public SortedMap<CountryTemplateId, CountryTemplateDef> countryTemplates() {
        return countryTemplates;
    }

    public Optional<CountryTemplateDef> countryTemplate(CountryTemplateId id) {
        return Optional.ofNullable(countryTemplates.get(Objects.requireNonNull(id, "id")));
    }

    /** Гарантовані змінні події, обчислені статично з області, сигналу й графа викликів. */
    public SortedMap<String, VarType> variablesOf(EventId id) {
        SortedMap<String, VarType> vars = resolvedVariables.get(Objects.requireNonNull(id, "id"));
        if (vars == null) {
            throw unknown("event.id", id);
        }
        return vars;
    }

    /** Усі мітки, які події додають ефектом {@code add_tag}, плюс мітки шаблонів держав. */
    public SortedSet<String> producedTags() {
        TreeSet<String> tags = new TreeSet<>();
        for (EventDef event : events.values()) {
            collectProducedTags(event.effects(), tags);
            for (EventChoiceDef choice : event.choices()) {
                collectProducedTags(choice.effects(), tags);
            }
        }
        for (EventWheelDef wheel : wheels.values()) {
            for (EventWheelSectorDef sector : wheel.sectors()) {
                collectProducedTags(sector.effects(), tags);
            }
        }
        for (CountryTemplateDef template : countryTemplates.values()) {
            tags.addAll(template.tags());
        }
        return Collections.unmodifiableSortedSet(tags);
    }

    /** Усі мітки, на які посилаються умови подій, {@code weight_tags} і переваги коліс. */
    public SortedSet<String> referencedTags() {
        TreeSet<String> tags = new TreeSet<>();
        for (EventDef event : events.values()) {
            tags.addAll(event.weightTags().keySet());
            event.conditions().ifPresent(cond -> collectConditionTags(cond, tags));
            for (EventChoiceDef choice : event.choices()) {
                choice.requires().ifPresent(cond -> collectConditionTags(cond, tags));
                collectEffectConditionTags(choice.effects(), tags);
            }
            collectEffectConditionTags(event.effects(), tags);
        }
        for (EventWheelDef wheel : wheels.values()) {
            for (WheelAdvantageDef adv : wheel.advantage()) {
                if (adv instanceof WheelAdvantageDef.ByTag(String tag, int ignored)) {
                    tags.add(tag);
                }
            }
            for (EventWheelSectorDef sector : wheel.sectors()) {
                collectEffectConditionTags(sector.effects(), tags);
            }
        }
        return Collections.unmodifiableSortedSet(tags);
    }

    /** Усі id ідеологій, згадані в умовах подій. */
    public SortedSet<IdeologyId> referencedIdeologies() {
        TreeSet<IdeologyId> result = new TreeSet<>();
        forEachCondition(cond -> {
            if (cond instanceof EventCondition.IdeologyCheck(List<IdeologyId> ids)) {
                result.addAll(ids);
            }
        });
        return Collections.unmodifiableSortedSet(result);
    }

    /** Усі id підкласифікацій, згадані в умовах подій. */
    public SortedSet<SubIdeologyId> referencedSubIdeologies() {
        TreeSet<SubIdeologyId> result = new TreeSet<>();
        forEachCondition(cond -> {
            if (cond instanceof EventCondition.SubIdeologyCheck(List<SubIdeologyId> ids)) {
                result.addAll(ids);
            }
        });
        return Collections.unmodifiableSortedSet(result);
    }

    /** Усі id аспектів релігій, згадані в умовах подій. */
    public SortedSet<AspectId> referencedAspects() {
        TreeSet<AspectId> result = new TreeSet<>();
        forEachCondition(cond -> {
            if (cond instanceof EventCondition.ReligionAspectCheck(List<AspectId> ids)) {
                result.addAll(ids);
            }
        });
        return Collections.unmodifiableSortedSet(result);
    }

    /** Усі id догматів релігій, згадані в умовах подій. */
    public SortedSet<DogmaId> referencedDogmas() {
        TreeSet<DogmaId> result = new TreeSet<>();
        forEachCondition(cond -> {
            if (cond instanceof EventCondition.ReligionDogmaCheck(List<DogmaId> ids)) {
                result.addAll(ids);
            }
        });
        return Collections.unmodifiableSortedSet(result);
    }

    /** Усі форми державності, на які посилаються шаблони держав з {@link TemplateNameDef.Pattern}. */
    public SortedSet<StateFormId> referencedStateForms() {
        TreeSet<StateFormId> result = new TreeSet<>();
        for (CountryTemplateDef template : countryTemplates.values()) {
            if (template.name() instanceof TemplateNameDef.Pattern(String ignored, StateFormId form)) {
                result.add(form);
            }
        }
        return Collections.unmodifiableSortedSet(result);
    }

    private void validateReferences() {
        for (EventDef event : events.values()) {
            String prefix = "event." + event.id();
            for (EventId other : event.exclusiveWith()) {
                if (!events.containsKey(other)) {
                    throw unknown(prefix + ".exclusive_with", other);
                }
            }
            event.outcomeWheel().ifPresent(wheelId -> requireWheel(prefix + ".outcome.wheel", wheelId));
            event.conditions().ifPresent(cond -> checkConditionEventRefs(prefix + ".conditions", cond));
            checkEffectEventRefs(prefix + ".effects", event.id(), event.effects());
            for (EventChoiceDef choice : event.choices()) {
                String cPrefix = prefix + ".choices." + choice.id();
                choice.requires().ifPresent(cond -> checkConditionEventRefs(cPrefix + ".requires", cond));
                choice.outcomeWheel().ifPresent(wheelId -> requireWheel(cPrefix + ".outcome.wheel", wheelId));
                checkEffectEventRefs(cPrefix + ".effects", event.id(), choice.effects());
            }
        }
        for (EventWheelDef wheel : wheels.values()) {
            for (EventWheelSectorDef sector : wheel.sectors()) {
                checkEffectEventRefs(
                        "wheel." + wheel.id() + ".sectors." + sector.id() + ".effects", null, sector.effects());
            }
        }
    }

    private void requireWheel(String field, EventWheelId wheelId) {
        if (!wheels.containsKey(wheelId)) {
            throw unknown(field, wheelId);
        }
    }

    private void checkConditionEventRefs(String field, EventCondition cond) {
        switch (cond) {
            case EventCondition.All(List<EventCondition> list) -> list.forEach(c -> checkConditionEventRefs(field, c));
            case EventCondition.Any(List<EventCondition> list) -> list.forEach(c -> checkConditionEventRefs(field, c));
            case EventCondition.Not(EventCondition inner) -> checkConditionEventRefs(field, inner);
            case EventCondition.AnyCountry(EventCondition inner) -> checkConditionEventRefs(field, inner);
            case EventCondition.AllCountries(EventCondition inner) -> checkConditionEventRefs(field, inner);
            case EventCondition.CountCountries(EventCondition where, LongRange ignored) ->
                checkConditionEventRefs(field, where);
            case EventCondition.AnyNeighbor(EventCondition inner) -> checkConditionEventRefs(field, inner);
            case EventCondition.AnyProvince(EventCondition inner) -> checkConditionEventRefs(field, inner);
            case EventCondition.AnyReligion(EventCondition inner) -> checkConditionEventRefs(field, inner);
            case EventCondition.InScope(VarRef ignored, EventCondition inner) -> checkConditionEventRefs(field, inner);
            case EventCondition.EventFiredCheck(EventId target, var ignored) -> {
                if (!events.containsKey(target)) {
                    throw unknown(field + ".event_fired", target);
                }
            }
            default -> {}
        }
    }

    private void checkEffectEventRefs(String field, EventId ownerEvent, List<EffectDef> effects) {
        for (EffectDef effect : effects) {
            switch (effect) {
                case EffectDef.QueueEvent(EventId target, var delay, var ignored) -> {
                    if (!events.containsKey(target)) {
                        throw unknown(field + ".queue_event", target);
                    }
                    if (ownerEvent != null && target.equals(ownerEvent) && delay.min() == 0) {
                        throw new ValidationException(
                                ErrorCode.SELF_REFERENCE, ErrorDetails.of("field", field + ".queue_event"));
                    }
                }
                case EffectDef.TriggerEvent(EventId target, var ignored) -> {
                    if (!events.containsKey(target)) {
                        throw unknown(field + ".trigger_event", target);
                    }
                    if (ownerEvent != null && target.equals(ownerEvent)) {
                        throw new ValidationException(
                                ErrorCode.SELF_REFERENCE, ErrorDetails.of("field", field + ".trigger_event"));
                    }
                }
                case EffectDef.EveryCountry(Optional<EventCondition> where, List<EffectDef> inner) -> {
                    where.ifPresent(cond -> checkConditionEventRefs(field + ".every_country.where", cond));
                    checkEffectEventRefs(field + ".every_country.effects", ownerEvent, inner);
                }
                case EffectDef.EveryProvince(Optional<EventCondition> where, List<EffectDef> inner) -> {
                    where.ifPresent(cond -> checkConditionEventRefs(field + ".every_province.where", cond));
                    checkEffectEventRefs(field + ".every_province.effects", ownerEvent, inner);
                }
                default -> {}
            }
        }
    }

    private SortedMap<EventId, SortedMap<String, VarType>> computeVariables() {
        TreeMap<EventId, TreeSet<EventId>> callers = new TreeMap<>();
        for (EventId id : events.keySet()) {
            callers.put(id, new TreeSet<>());
        }
        for (EventDef event : events.values()) {
            TreeSet<EventId> targets = new TreeSet<>();
            collectCalledEvents(event.effects(), targets);
            event.outcomeWheel().ifPresent(w -> collectWheelCalledEvents(wheels.get(w), targets));
            for (EventChoiceDef choice : event.choices()) {
                collectCalledEvents(choice.effects(), targets);
                choice.outcomeWheel().ifPresent(w -> collectWheelCalledEvents(wheels.get(w), targets));
            }
            for (EventId target : targets) {
                callers.get(target).add(event.id());
            }
        }

        TreeMap<EventId, TreeMap<String, VarType>> current = new TreeMap<>();
        for (EventDef event : events.values()) {
            if (!(event.trigger() instanceof EventTrigger.Queued)) {
                current.put(event.id(), baseVariables(event));
            }
        }

        // Нерухома точка для подій з trigger: queued — змінна гарантована, якщо її передають усі досяжні виклики.
        boolean changed = true;
        while (changed) {
            changed = false;
            for (EventDef event : events.values()) {
                if (!(event.trigger() instanceof EventTrigger.Queued)) {
                    continue;
                }
                TreeMap<String, VarType> inherited = null;
                for (EventId caller : callers.get(event.id())) {
                    TreeMap<String, VarType> callerVars = current.get(caller);
                    if (callerVars == null) {
                        continue;
                    }
                    if (inherited == null) {
                        inherited = new TreeMap<>(callerVars);
                    } else {
                        inherited.entrySet().removeIf(entry -> callerVars.get(entry.getKey()) != entry.getValue());
                    }
                }
                if (inherited == null) {
                    continue;
                }
                TreeMap<String, VarType> next = new TreeMap<>(inherited);
                next.putAll(baseVariables(event));
                TreeMap<String, VarType> prev = current.get(event.id());
                if (!next.equals(prev)) {
                    current.put(event.id(), next);
                    changed = true;
                }
            }
        }

        TreeMap<EventId, SortedMap<String, VarType>> result = new TreeMap<>();
        for (EventDef event : events.values()) {
            TreeMap<String, VarType> vars = current.getOrDefault(event.id(), baseVariables(event));
            result.put(event.id(), Collections.unmodifiableSortedMap(vars));
        }
        return Collections.unmodifiableSortedMap(result);
    }

    private static TreeMap<String, VarType> baseVariables(EventDef event) {
        TreeMap<String, VarType> vars = new TreeMap<>();
        if (event.trigger() instanceof EventTrigger.Signal(EventSignal signal)) {
            vars.putAll(signal.variables());
        }
        event.scope()
                .implicitVar()
                .ifPresent(name -> vars.put(name, event.scope().varType().orElseThrow()));
        return vars;
    }

    private void collectWheelCalledEvents(EventWheelDef wheel, TreeSet<EventId> targets) {
        for (EventWheelSectorDef sector : wheel.sectors()) {
            collectCalledEvents(sector.effects(), targets);
        }
    }

    private void collectCalledEvents(List<EffectDef> effects, TreeSet<EventId> targets) {
        for (EffectDef effect : effects) {
            switch (effect) {
                case EffectDef.QueueEvent(EventId target, var ignored1, var ignored2) -> targets.add(target);
                case EffectDef.TriggerEvent(EventId target, var ignored) -> targets.add(target);
                case EffectDef.EveryCountry(var ignored, List<EffectDef> inner) -> collectCalledEvents(inner, targets);
                case EffectDef.EveryProvince(var ignored, List<EffectDef> inner) -> collectCalledEvents(inner, targets);
                default -> {}
            }
        }
    }

    private void validateSemantics() {
        for (EventDef event : events.values()) {
            String prefix = "event." + event.id();
            SortedMap<String, VarType> vars = resolvedVariables.get(event.id());
            event.title().validateVariables(prefix + ".title", vars);
            event.text().validateVariables(prefix + ".text", vars);
            event.conditions().ifPresent(cond -> validateCondition(prefix + ".conditions", cond, event.scope(), vars));
            validateEffects(prefix + ".effects", event.id(), event.effects(), event.scope(), vars);
            event.outcomeWheel()
                    .ifPresent(wheelId -> validateWheelForEvent(
                            prefix + ".outcome.wheel", event.id(), wheels.get(wheelId), event.scope(), vars));
            for (EventChoiceDef choice : event.choices()) {
                String cPrefix = prefix + ".choices." + choice.id();
                choice.text().validateVariables(cPrefix + ".text", vars);
                choice.requires()
                        .ifPresent(cond -> validateCondition(cPrefix + ".requires", cond, event.scope(), vars));
                validateEffects(cPrefix + ".effects", event.id(), choice.effects(), event.scope(), vars);
                choice.outcomeWheel()
                        .ifPresent(wheelId -> validateWheelForEvent(
                                cPrefix + ".outcome.wheel", event.id(), wheels.get(wheelId), event.scope(), vars));
            }
        }
    }

    private void validateWheelForEvent(
            String field, EventId ownerEvent, EventWheelDef wheel, EventScope scope, Map<String, VarType> vars) {
        for (WheelAdvantageDef adv : wheel.advantage()) {
            if (adv instanceof WheelAdvantageDef.ByStat && scope != EventScope.COUNTRY) {
                throw scopeConflict(field + ".advantage", scope);
            }
        }
        for (EventWheelSectorDef sector : wheel.sectors()) {
            String sField = "wheel." + wheel.id() + ".sectors." + sector.id() + ".effects";
            validateEffects(sField, ownerEvent, sector.effects(), scope, vars);
        }
    }

    private void validateCondition(String field, EventCondition cond, EventScope scope, Map<String, VarType> vars) {
        switch (cond) {
            case EventCondition.All(List<EventCondition> list) ->
                list.forEach(c -> validateCondition(field, c, scope, vars));
            case EventCondition.Any(List<EventCondition> list) ->
                list.forEach(c -> validateCondition(field, c, scope, vars));
            case EventCondition.Not(EventCondition inner) -> validateCondition(field, inner, scope, vars);
            case EventCondition.HasTag ignored -> {}
            case EventCondition.HasAnyTag ignored -> {}
            case EventCondition.LacksTag ignored -> {}
            case EventCondition.YearCheck ignored -> {}
            case EventCondition.TurnCheck ignored -> {}
            case EventCondition.WorldFlagCheck ignored -> {}
            case EventCondition.WorldCounterCheck ignored -> {}
            case EventCondition.EventFiredCheck ignored -> {}
            case EventCondition.FlagCheck ignored -> requireNonWorld(field + ".flag", scope);
            case EventCondition.CounterCheck ignored -> requireNonWorld(field + ".counter", scope);
            case EventCondition.StatCheck ignored -> requireCountry(field + ".stat", scope);
            case EventCondition.IdeologyCheck ignored -> requireCountry(field + ".ideology", scope);
            case EventCondition.SubIdeologyCheck ignored -> requireCountry(field + ".sub_ideology", scope);
            case EventCondition.DevelopmentCheck ignored -> requireCountry(field + ".development", scope);
            case EventCondition.NuclearCheck ignored -> requireCountry(field + ".nuclear", scope);
            case EventCondition.SecularCheck ignored -> requireCountry(field + ".secular", scope);
            case EventCondition.ControlCheck ignored -> requireCountry(field + ".is_player", scope);
            case EventCondition.ReligionRefCheck(VarRef ref) -> {
                requireCountry(field + ".religion", scope);
                VarType type = ref.resolve(field + ".religion", vars);
                if (type != VarType.RELIGION) {
                    throw new ValidationException(
                            ErrorCode.INVALID_TEMPLATE, ErrorDetails.of("field", field + ".religion", "value", ref));
                }
            }
            case EventCondition.ReligionAspectCheck ignored -> {
                if (scope != EventScope.COUNTRY && scope != EventScope.RELIGION) {
                    throw scopeConflict(field + ".religion_aspect", scope);
                }
            }
            case EventCondition.ReligionDogmaCheck ignored -> {
                if (scope != EventScope.COUNTRY && scope != EventScope.RELIGION) {
                    throw scopeConflict(field + ".religion_dogma", scope);
                }
            }
            case EventCondition.AnyCountry(EventCondition inner) ->
                validateCondition(
                        field + ".any_country", inner, EventScope.COUNTRY, withScopeVar(vars, EventScope.COUNTRY));
            case EventCondition.AllCountries(EventCondition inner) ->
                validateCondition(
                        field + ".all_countries", inner, EventScope.COUNTRY, withScopeVar(vars, EventScope.COUNTRY));
            case EventCondition.CountCountries(EventCondition where, LongRange ignored) ->
                validateCondition(
                        field + ".count_countries", where, EventScope.COUNTRY, withScopeVar(vars, EventScope.COUNTRY));
            case EventCondition.AnyNeighbor(EventCondition inner) -> {
                requireCountry(field + ".any_neighbor", scope);
                validateCondition(
                        field + ".any_neighbor", inner, EventScope.COUNTRY, withScopeVar(vars, EventScope.COUNTRY));
            }
            case EventCondition.AnyProvince(EventCondition inner) -> {
                if (scope != EventScope.COUNTRY && scope != EventScope.WORLD) {
                    throw scopeConflict(field + ".any_province", scope);
                }
                validateCondition(
                        field + ".any_province", inner, EventScope.PROVINCE, withScopeVar(vars, EventScope.PROVINCE));
            }
            case EventCondition.AnyReligion(EventCondition inner) ->
                validateCondition(
                        field + ".any_religion", inner, EventScope.RELIGION, withScopeVar(vars, EventScope.RELIGION));
            case EventCondition.InScope(VarRef target, EventCondition inner) -> {
                VarType resolved = target.resolve(field + ".in", vars);
                EventScope targetScope = resolved.toScope()
                        .orElseThrow(() -> new ValidationException(
                                ErrorCode.INVALID_TEMPLATE, ErrorDetails.of("field", field + ".in", "value", target)));
                validateCondition(field + ".in", inner, targetScope, vars);
            }
        }
    }

    private void validateEffects(
            String field, EventId ownerEvent, List<EffectDef> effects, EventScope scope, Map<String, VarType> vars) {
        for (EffectDef effect : effects) {
            switch (effect) {
                case EffectDef.AddTag ignored -> {}
                case EffectDef.RemoveTag ignored -> {}
                case EffectDef.SetWorldFlag ignored -> {}
                case EffectDef.ClearWorldFlag ignored -> {}
                case EffectDef.ChangeWorldCounter ignored -> {}
                case EffectDef.GlobalModifier ignored -> {}
                case EffectDef.SetFlag ignored -> requireNonWorld(field + ".set_flag", scope);
                case EffectDef.ClearFlag ignored -> requireNonWorld(field + ".clear_flag", scope);
                case EffectDef.ChangeCounter ignored -> requireNonWorld(field + ".change_counter", scope);
                case EffectDef.AddModifier ignored -> requireCountry(field + ".add_modifier", scope);
                case EffectDef.ChangeStat ignored -> requireCountry(field + ".change_stat", scope);
                case EffectDef.ChangeFateTokens ignored -> requireCountry(field + ".fate_tokens", scope);
                case EffectDef.QueueEvent(EventId target, var delay, Optional<VarRef> targetScopeRef) -> {
                    if (target.equals(ownerEvent) && delay.min() == 0) {
                        throw new ValidationException(
                                ErrorCode.SELF_REFERENCE, ErrorDetails.of("field", field + ".queue_event"));
                    }
                    validateTargetScope(field + ".queue_event", target, targetScopeRef, scope, vars);
                }
                case EffectDef.TriggerEvent(EventId target, Optional<VarRef> targetScopeRef) -> {
                    if (target.equals(ownerEvent)) {
                        throw new ValidationException(
                                ErrorCode.SELF_REFERENCE, ErrorDetails.of("field", field + ".trigger_event"));
                    }
                    validateTargetScope(field + ".trigger_event", target, targetScopeRef, scope, vars);
                }
                case EffectDef.EveryCountry(Optional<EventCondition> where, List<EffectDef> inner) -> {
                    Map<String, VarType> innerVars = withScopeVar(vars, EventScope.COUNTRY);
                    where.ifPresent(cond ->
                            validateCondition(field + ".every_country.where", cond, EventScope.COUNTRY, innerVars));
                    validateEffects(field + ".every_country.effects", ownerEvent, inner, EventScope.COUNTRY, innerVars);
                }
                case EffectDef.EveryProvince(Optional<EventCondition> where, List<EffectDef> inner) -> {
                    if (scope != EventScope.COUNTRY && scope != EventScope.WORLD) {
                        throw scopeConflict(field + ".every_province", scope);
                    }
                    Map<String, VarType> innerVars = withScopeVar(vars, EventScope.PROVINCE);
                    where.ifPresent(cond ->
                            validateCondition(field + ".every_province.where", cond, EventScope.PROVINCE, innerVars));
                    validateEffects(
                            field + ".every_province.effects", ownerEvent, inner, EventScope.PROVINCE, innerVars);
                }
            }
        }
    }

    private void validateTargetScope(
            String field,
            EventId targetId,
            Optional<VarRef> targetScopeRef,
            EventScope currentScope,
            Map<String, VarType> vars) {
        EventDef target = events.get(targetId);
        if (targetScopeRef.isPresent()) {
            VarRef ref = targetScopeRef.get();
            VarType type = ref.resolve(field + ".scope", vars);
            EventScope resolvedScope = type.toScope()
                    .orElseThrow(() -> new ValidationException(
                            ErrorCode.INVALID_TEMPLATE, ErrorDetails.of("field", field + ".scope", "value", ref)));
            if (resolvedScope != target.scope()) {
                throw new ValidationException(
                        ErrorCode.CONFLICTING_FIELDS,
                        ErrorDetails.of("field", field + ".scope", "value", resolvedScope.key()));
            }
        } else if (target.scope() != EventScope.WORLD && target.scope() != currentScope) {
            throw new ValidationException(
                    ErrorCode.CONFLICTING_FIELDS,
                    ErrorDetails.of(
                            "field", field + ".scope", "value", target.scope().key()));
        }
    }

    private static Map<String, VarType> withScopeVar(Map<String, VarType> vars, EventScope scope) {
        TreeMap<String, VarType> copy = new TreeMap<>(vars);
        scope.implicitVar().ifPresent(name -> copy.put(name, scope.varType().orElseThrow()));
        return copy;
    }

    private static void requireCountry(String field, EventScope scope) {
        if (scope != EventScope.COUNTRY) {
            throw scopeConflict(field, scope);
        }
    }

    private static void requireNonWorld(String field, EventScope scope) {
        if (scope == EventScope.WORLD) {
            throw scopeConflict(field, scope);
        }
    }

    private static ValidationException scopeConflict(String field, EventScope scope) {
        return new ValidationException(
                ErrorCode.CONFLICTING_FIELDS, ErrorDetails.of("field", field, "value", scope.key()));
    }

    private static ValidationException unknown(String field, Object value) {
        return new ValidationException(ErrorCode.UNKNOWN_REFERENCE, ErrorDetails.of("field", field, "value", value));
    }

    private static void collectProducedTags(List<EffectDef> effects, TreeSet<String> tags) {
        for (EffectDef effect : effects) {
            switch (effect) {
                case EffectDef.AddTag(String tag) -> tags.add(tag);
                case EffectDef.EveryCountry(var ignored, List<EffectDef> inner) -> collectProducedTags(inner, tags);
                case EffectDef.EveryProvince(var ignored, List<EffectDef> inner) -> collectProducedTags(inner, tags);
                default -> {}
            }
        }
    }

    private static void collectEffectConditionTags(List<EffectDef> effects, TreeSet<String> tags) {
        for (EffectDef effect : effects) {
            switch (effect) {
                case EffectDef.EveryCountry(Optional<EventCondition> where, List<EffectDef> inner) -> {
                    where.ifPresent(cond -> collectConditionTags(cond, tags));
                    collectEffectConditionTags(inner, tags);
                }
                case EffectDef.EveryProvince(Optional<EventCondition> where, List<EffectDef> inner) -> {
                    where.ifPresent(cond -> collectConditionTags(cond, tags));
                    collectEffectConditionTags(inner, tags);
                }
                default -> {}
            }
        }
    }

    private static void collectConditionTags(EventCondition cond, TreeSet<String> tags) {
        switch (cond) {
            case EventCondition.HasTag(String tag) -> tags.add(tag);
            case EventCondition.HasAnyTag(List<String> list) -> tags.addAll(list);
            case EventCondition.LacksTag(String tag) -> tags.add(tag);
            case EventCondition.All(List<EventCondition> list) -> list.forEach(c -> collectConditionTags(c, tags));
            case EventCondition.Any(List<EventCondition> list) -> list.forEach(c -> collectConditionTags(c, tags));
            case EventCondition.Not(EventCondition inner) -> collectConditionTags(inner, tags);
            case EventCondition.AnyCountry(EventCondition inner) -> collectConditionTags(inner, tags);
            case EventCondition.AllCountries(EventCondition inner) -> collectConditionTags(inner, tags);
            case EventCondition.CountCountries(EventCondition where, LongRange ignored) ->
                collectConditionTags(where, tags);
            case EventCondition.AnyNeighbor(EventCondition inner) -> collectConditionTags(inner, tags);
            case EventCondition.AnyProvince(EventCondition inner) -> collectConditionTags(inner, tags);
            case EventCondition.AnyReligion(EventCondition inner) -> collectConditionTags(inner, tags);
            case EventCondition.InScope(VarRef ignored, EventCondition inner) -> collectConditionTags(inner, tags);
            default -> {}
        }
    }

    private void forEachCondition(java.util.function.Consumer<EventCondition> visitor) {
        for (EventDef event : events.values()) {
            event.conditions().ifPresent(cond -> walkCondition(cond, visitor));
            walkEffectConditions(event.effects(), visitor);
            for (EventChoiceDef choice : event.choices()) {
                choice.requires().ifPresent(cond -> walkCondition(cond, visitor));
                walkEffectConditions(choice.effects(), visitor);
            }
        }
        for (EventWheelDef wheel : wheels.values()) {
            for (EventWheelSectorDef sector : wheel.sectors()) {
                walkEffectConditions(sector.effects(), visitor);
            }
        }
    }

    private static void walkEffectConditions(
            List<EffectDef> effects, java.util.function.Consumer<EventCondition> visitor) {
        for (EffectDef effect : effects) {
            switch (effect) {
                case EffectDef.EveryCountry(Optional<EventCondition> where, List<EffectDef> inner) -> {
                    where.ifPresent(cond -> walkCondition(cond, visitor));
                    walkEffectConditions(inner, visitor);
                }
                case EffectDef.EveryProvince(Optional<EventCondition> where, List<EffectDef> inner) -> {
                    where.ifPresent(cond -> walkCondition(cond, visitor));
                    walkEffectConditions(inner, visitor);
                }
                default -> {}
            }
        }
    }

    private static void walkCondition(EventCondition cond, java.util.function.Consumer<EventCondition> visitor) {
        visitor.accept(cond);
        switch (cond) {
            case EventCondition.All(List<EventCondition> list) -> list.forEach(c -> walkCondition(c, visitor));
            case EventCondition.Any(List<EventCondition> list) -> list.forEach(c -> walkCondition(c, visitor));
            case EventCondition.Not(EventCondition inner) -> walkCondition(inner, visitor);
            case EventCondition.AnyCountry(EventCondition inner) -> walkCondition(inner, visitor);
            case EventCondition.AllCountries(EventCondition inner) -> walkCondition(inner, visitor);
            case EventCondition.CountCountries(EventCondition where, LongRange ignored) ->
                walkCondition(where, visitor);
            case EventCondition.AnyNeighbor(EventCondition inner) -> walkCondition(inner, visitor);
            case EventCondition.AnyProvince(EventCondition inner) -> walkCondition(inner, visitor);
            case EventCondition.AnyReligion(EventCondition inner) -> walkCondition(inner, visitor);
            case EventCondition.InScope(VarRef ignored, EventCondition inner) -> walkCondition(inner, visitor);
            default -> {}
        }
    }
}
