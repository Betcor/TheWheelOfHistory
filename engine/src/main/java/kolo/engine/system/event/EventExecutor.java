package kolo.engine.system.event;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.SortedMap;
import java.util.TreeMap;
import java.util.TreeSet;
import kolo.engine.content.CountRange;
import kolo.engine.content.EventBalanceDef;
import kolo.engine.content.ModifierDef;
import kolo.engine.content.event.ChoiceCost;
import kolo.engine.content.event.EffectDef;
import kolo.engine.content.event.EventCondition;
import kolo.engine.content.event.EventContent;
import kolo.engine.content.event.EventDef;
import kolo.engine.content.event.EventId;
import kolo.engine.content.event.EventOnce;
import kolo.engine.content.event.EventPool;
import kolo.engine.content.event.EventScope;
import kolo.engine.content.event.EventTrigger;
import kolo.engine.content.event.EventVisibility;
import kolo.engine.content.event.EventWheelDef;
import kolo.engine.content.event.EventWheelSectorDef;
import kolo.engine.content.event.VarRef;
import kolo.engine.content.event.WheelAdvantageDef;
import kolo.engine.modifier.Modifier;
import kolo.engine.modifier.ModifierSource;
import kolo.engine.modifier.ModifierTarget;
import kolo.engine.modifier.Modifiers;
import kolo.engine.modifier.SourceKind;
import kolo.engine.rng.Rng;
import kolo.engine.state.Country;
import kolo.engine.state.CountryId;
import kolo.engine.state.EventInstanceId;
import kolo.engine.state.EventTarget;
import kolo.engine.state.EventVar;
import kolo.engine.state.FateTokens;
import kolo.engine.state.PendingEventChoice;
import kolo.engine.state.Province;
import kolo.engine.state.ProvinceId;
import kolo.engine.state.QueuedEvent;
import kolo.engine.state.Religion;
import kolo.engine.state.ReligionId;
import kolo.engine.state.RollId;
import kolo.engine.state.Stat;
import kolo.engine.state.WorldState;
import kolo.engine.system.economy.EconomyCalculator;
import kolo.engine.turn.GameEvent;
import kolo.engine.turn.TurnContext;
import kolo.engine.wheel.Advantage;
import kolo.engine.wheel.AppliedModifier;
import kolo.engine.wheel.Sector;
import kolo.engine.wheel.Wheel;
import kolo.engine.wheel.WheelKind;
import kolo.engine.wheel.WheelSpin;

/**
 * Виконання подій: перевірка допустимості (одноразовість, пауза, взаємовиключність, ліміти надзвичайних подій),
 * застосування ефектів, обертання коліс наслідків, постановка в чергу й обмеження глибини миттєвих викликів
 * (ADR 0018, {@code docs/EVENTS.md §5–8}).
 */
final class EventExecutor {

    static final WheelKind KIND_GLOBAL_INTERVAL = new WheelKind("event_global_interval");
    static final WheelKind KIND_POOL_GLOBAL = new WheelKind("event_pool_global");
    static final WheelKind KIND_POOL_INTERNAL = new WheelKind("event_pool_internal");
    static final WheelKind KIND_POOL_RELIGION = new WheelKind("event_pool_religion");
    static final WheelKind KIND_WATCH = new WheelKind("event_watch");
    static final WheelKind KIND_AI_CHOICE = new WheelKind("event_ai_choice");
    static final String EXTRAORDINARY_TAG = "extraordinary";

    private final EventContent events;
    private final EventEvaluator evaluator;
    private final TreeMap<EventId, TreeSet<EventId>> exclusivePartners;

    EventExecutor(EventContent events) {
        this.events = Objects.requireNonNull(events, "events");
        this.evaluator = new EventEvaluator(events);
        this.exclusivePartners = buildExclusivePartners(events);
    }

    EventEvaluator evaluator() {
        return evaluator;
    }

    /**
     * Потік RNG події за ADR 0018: {@code event:<eventId>:<scopeKey>}.
     * Додавання нової події не зсуває кидків інших подій.
     */
    static Rng eventRng(TurnContext ctx, EventId eventId, EventTarget target) {
        return ctx.rng().fork("event:" + eventId.value() + ":" + target.key());
    }

    /** Повертає мапу змінних із доданою неявною змінною області (якщо не {@code world}). */
    static SortedMap<String, EventVar> withImplicitScopeVar(
            EventScope scope, EventTarget target, Map<String, EventVar> vars) {
        TreeMap<String, EventVar> copy = new TreeMap<>(vars);
        scope.implicitVar().ifPresent(name -> EventVar.fromTarget(target).ifPresent(val -> copy.put(name, val)));
        return copy;
    }

    /** Чи може подія настати в області {@code target} на поточному ході. */
    boolean isEligible(
            WorldState draft,
            TurnContext ctx,
            EventDef event,
            EventTarget target,
            Map<String, EventVar> vars,
            boolean checkExtraordinaryLimits) {
        if (event.deprecated() || target.scope() != event.scope() || !evaluator.exists(draft, target)) {
            return false;
        }
        int turn = ctx.turn();
        if (event.once() == EventOnce.WORLD && draft.hasEventFired(event.id())) {
            return false;
        }
        if (event.once() == EventOnce.SCOPE
                && draft.firedRecord(event.id(), target).isPresent()) {
            return false;
        }
        if (event.cooldown() > 0) {
            var record = draft.firedRecord(event.id(), target);
            if (record.isPresent() && turn - record.get().lastTurn() < event.cooldown()) {
                return false;
            }
        }
        if (blockedByExclusive(draft, event, target)) {
            return false;
        }
        if (checkExtraordinaryLimits && event.extraordinary() && !extraordinaryAllowed(draft, ctx)) {
            return false;
        }
        SortedMap<String, EventVar> effectiveVars = withImplicitScopeVar(event.scope(), target, vars);
        return event.conditions().isEmpty()
                || evaluator.matches(draft, event.conditions().get(), target, effectiveVars, turn);
    }

    /**
     * Запускає подію: записує факт спрацювання, виконує негайні ефекти, ставить вибір у {@code pendingChoices} або
     * крутить колесо наслідків і додає {@link GameEvent#TYPE_EVENT_FIRED} до звіту року.
     */
    void fire(
            WorldState draft,
            TurnContext ctx,
            EventDef event,
            EventTarget target,
            Map<String, EventVar> vars,
            List<RollId> triggerRolls,
            boolean rootExtraordinary,
            int depth,
            boolean inChoicePhase) {
        SortedMap<String, EventVar> effectiveVars = withImplicitScopeVar(event.scope(), target, vars);
        draft.recordEventFired(event.id(), target, ctx.turn());
        if (rootExtraordinary && event.extraordinary()) {
            draft.setLastExtraordinaryTurn(ctx.turn());
        }

        EventInstanceId instanceId = ctx.nextEventId();
        List<RollId> allRolls = new ArrayList<>(triggerRolls);
        boolean isGlobal = event.trigger() instanceof EventTrigger.Pool(EventPool pool) && pool == EventPool.GLOBAL;

        executeEffects(draft, ctx, event.id(), isGlobal, event.effects(), target, effectiveVars, depth, inChoicePhase);

        String outcomeSectorId = null;
        boolean pendingChoice = !event.choices().isEmpty();
        if (pendingChoice) {
            Optional<CountryId> chooser = evaluator.chooserOf(draft, target);
            draft.pendingChoices()
                    .put(
                            instanceId,
                            new PendingEventChoice(instanceId, event.id(), target, chooser, ctx.turn(), effectiveVars));
        } else if (event.outcomeWheel().isPresent()) {
            EventWheelDef wheelDef = events.wheel(event.outcomeWheel().get()).orElse(null);
            if (wheelDef != null) {
                OutcomeSpin outcome = spinOutcomeWheel(draft, ctx, event.id(), wheelDef, target, "outcome");
                allRolls.add(outcome.rollId());
                outcomeSectorId = outcome.sector().id();
                executeEffects(
                        draft,
                        ctx,
                        event.id(),
                        isGlobal,
                        outcome.sector().effects(),
                        target,
                        effectiveVars,
                        depth,
                        inChoicePhase);
            }
        }

        String title = EventTextRenderer.render(draft, event.title(), effectiveVars, ctx.year());
        String text = EventTextRenderer.render(draft, event.text(), effectiveVars, ctx.year());
        TreeMap<String, String> data = new TreeMap<>();
        data.put("event_id", event.id().value());
        data.put("scope", target.scope().key());
        data.put("target", target.key());
        data.put("title", title);
        data.put("text", text);
        data.put("extraordinary", Boolean.toString(event.extraordinary()));
        data.put("pending_choice", Boolean.toString(pendingChoice));
        if (outcomeSectorId != null) {
            data.put("outcome_sector", outcomeSectorId);
        }

        List<String> eventTags = event.extraordinary() ? List.of(EXTRAORDINARY_TAG) : List.of();
        ctx.addEvent(new GameEvent(
                instanceId,
                ctx.turn(),
                null,
                GameEvent.TYPE_EVENT_FIRED,
                event.visibility(),
                evaluator.actorsOf(draft, target, effectiveVars),
                Optional.of(target),
                data,
                allRolls,
                event.importance(),
                eventTags));
    }

    /** Виконує список ефектів у порядку запису; нездійсненні ефекти пропускаються з {@code EFFECT_SKIPPED}. */
    void executeEffects(
            WorldState draft,
            TurnContext ctx,
            EventId eventId,
            boolean isGlobal,
            List<EffectDef> effects,
            EventTarget target,
            Map<String, EventVar> vars,
            int depth,
            boolean inChoicePhase) {
        int delayIndex = 0;
        for (EffectDef effect : effects) {
            switch (effect) {
                case EffectDef.AddTag(String tag) -> applyTag(draft, ctx, eventId, target, tag, true);
                case EffectDef.RemoveTag(String tag) -> applyTag(draft, ctx, eventId, target, tag, false);
                case EffectDef.SetFlag(String flag) -> applyFlag(draft, ctx, eventId, target, flag, true);
                case EffectDef.ClearFlag(String flag) -> applyFlag(draft, ctx, eventId, target, flag, false);
                case EffectDef.SetWorldFlag(String flag) -> draft.flags().put(flag, ctx.turn());
                case EffectDef.ClearWorldFlag(String flag) -> draft.flags().remove(flag);
                case EffectDef.ChangeCounter(String counter, long delta) ->
                    applyCounter(draft, ctx, eventId, target, counter, delta);
                case EffectDef.ChangeWorldCounter(String counter, long delta) ->
                    draft.counters().put(counter, saturatingAdd(draft.counters().getOrDefault(counter, 0L), delta));
                case EffectDef.AddModifier(ModifierDef modifierDef, int duration) ->
                    applyCountryModifier(draft, ctx, eventId, isGlobal, target, modifierDef, duration, inChoicePhase);
                case EffectDef.GlobalModifier(ModifierDef modifierDef, int duration) ->
                    applyGlobalModifier(draft, ctx, eventId, modifierDef, duration, inChoicePhase);
                case EffectDef.ChangeStat(Stat stat, long delta) ->
                    applyChangeStat(draft, ctx, eventId, target, stat, delta);
                case EffectDef.ChangeFateTokens(int delta) -> applyFateTokens(draft, ctx, eventId, target, delta);
                case EffectDef.QueueEvent(EventId nextId, CountRange delay, Optional<VarRef> scopeRef) ->
                    applyQueueEvent(draft, ctx, eventId, nextId, delay, scopeRef, target, vars, delayIndex++);
                case EffectDef.TriggerEvent(EventId nextId, Optional<VarRef> scopeRef) ->
                    applyTriggerEvent(draft, ctx, eventId, nextId, scopeRef, target, vars, depth, inChoicePhase);
                case EffectDef.EveryCountry(Optional<EventCondition> where, List<EffectDef> inner) -> {
                    for (CountryId countryId : List.copyOf(draft.countries().keySet())) {
                        EventTarget countryTarget = EventTarget.of(countryId);
                        SortedMap<String, EventVar> innerVars =
                                EventEvaluator.withVar(vars, "country", EventVar.of(countryId));
                        if (where.isEmpty()
                                || evaluator.matches(draft, where.get(), countryTarget, innerVars, ctx.turn())) {
                            executeEffects(
                                    draft,
                                    ctx,
                                    eventId,
                                    isGlobal,
                                    inner,
                                    countryTarget,
                                    innerVars,
                                    depth,
                                    inChoicePhase);
                        }
                    }
                }
                case EffectDef.EveryProvince(Optional<EventCondition> where, List<EffectDef> inner) ->
                    applyEveryProvince(draft, ctx, eventId, isGlobal, where, inner, target, vars, depth, inChoicePhase);
            }
        }
    }

    /** Крутить колесо наслідків події з перевагою від показників, міток і модифікаторів держави. */
    OutcomeSpin spinOutcomeWheel(
            WorldState draft,
            TurnContext ctx,
            EventId eventId,
            EventWheelDef wheelDef,
            EventTarget target,
            String rngSubLabel) {
        WheelKind kind = new WheelKind(wheelDef.id().value());
        List<AppliedModifier> contributions = new ArrayList<>();
        Country country = target instanceof EventTarget.Country(CountryId id)
                ? draft.countries().get(id)
                : null;
        if (country != null) {
            contributions.addAll(Modifiers.contributions(country.modifiers(), ModifierTarget.wheel(kind), ctx.turn()));
        }
        for (WheelAdvantageDef adv : wheelDef.advantage()) {
            switch (adv) {
                case WheelAdvantageDef.ByStat(Stat stat, int per, int value) -> {
                    if (country != null) {
                        long statVal = evaluator.effectiveStat(country, stat, ctx.turn());
                        long steps = Math.floorDiv(statVal, per);
                        int contrib = Math.clamp(steps * (long) value, Advantage.MIN, Advantage.MAX);
                        if (contrib != 0) {
                            String statKey = stat.name().toLowerCase(Locale.ROOT);
                            contributions.add(
                                    new AppliedModifier("stat:" + statKey, "wheel.advantage.stat." + statKey, contrib));
                        }
                    }
                }
                case WheelAdvantageDef.ByTag(String tag, int value) -> {
                    if (evaluator.tagsOf(draft, target).contains(tag)) {
                        contributions.add(new AppliedModifier("tag:" + tag, "wheel.advantage.tag." + tag, value));
                    }
                }
            }
        }
        Advantage advantage = Advantage.of(contributions);
        List<Sector<EventWheelSectorDef>> sectors =
                new ArrayList<>(wheelDef.sectors().size());
        for (EventWheelSectorDef s : wheelDef.sectors()) {
            sectors.add(new Sector<>(s.id(), s.weight(), s, s.quality(), s.tier(), List.of()));
        }
        int strength = ctx.content().balance().wheel().strength(kind);
        Rng rng = eventRng(ctx, eventId, target).fork(rngSubLabel);
        WheelSpin<EventWheelSectorDef> spin = Wheel.spin(rng, kind, sectors, advantage, strength, ctx.turn(), null);
        RollId rollId = ctx.recordRoll(spin.record());
        return new OutcomeSpin(rollId, spin.outcome().value());
    }

    /** Чи може держава сплатити ціну варіанта вибору. */
    static boolean canAfford(Country country, ChoiceCost cost) {
        return country.treasury() >= cost.treasury() && country.fateTokens() >= cost.fateTokens();
    }

    /** Списує ціну варіанта з держави. */
    static void payCost(Country country, ChoiceCost cost) {
        if (cost.treasury() > 0) {
            country.setTreasury(Math.max(0L, country.treasury() - cost.treasury()));
        }
        if (cost.fateTokens() > 0) {
            country.setFateTokens(Math.clamp(country.fateTokens() - cost.fateTokens(), 0, FateTokens.MAX));
        }
    }

    /** Записує у звіт пропуск нездійсненного ефекту замість кидання винятку (ADR 0018). */
    void recordEffectSkipped(
            WorldState draft, TurnContext ctx, EventId eventId, EventTarget target, String effectKind, String reason) {
        TreeMap<String, String> data = new TreeMap<>();
        data.put("event_id", eventId.value());
        data.put("effect", effectKind);
        data.put("reason", reason);
        data.put("target", target.key());
        ctx.addEvent(new GameEvent(
                ctx.nextEventId(),
                ctx.turn(),
                null,
                GameEvent.TYPE_EFFECT_SKIPPED,
                EventVisibility.SECRET,
                evaluator.actorsOf(draft, target, Collections.emptySortedMap()),
                Optional.of(target),
                data,
                List.of(),
                1,
                List.of()));
    }

    private void applyTag(
            WorldState draft, TurnContext ctx, EventId eventId, EventTarget target, String tag, boolean add) {
        String effectKind = add ? "add_tag" : "remove_tag";
        switch (target) {
            case EventTarget.World ignored -> {
                if (add) {
                    draft.tags().add(tag);
                } else {
                    draft.tags().remove(tag);
                }
            }
            case EventTarget.Country(CountryId id) -> {
                Country country = draft.countries().get(id);
                if (country == null) {
                    recordEffectSkipped(draft, ctx, eventId, target, effectKind, "country_missing");
                    return;
                }
                if (add) {
                    country.tags().add(tag);
                } else {
                    country.tags().remove(tag);
                }
            }
            case EventTarget.Province(ProvinceId id) -> {
                Province province = draft.provinces().get(id);
                if (province == null) {
                    recordEffectSkipped(draft, ctx, eventId, target, effectKind, "province_missing");
                    return;
                }
                if (add) {
                    province.tags().add(tag);
                } else {
                    province.tags().remove(tag);
                }
            }
            case EventTarget.Religion(ReligionId id) -> {
                Religion religion = draft.religions().get(id);
                if (religion == null) {
                    recordEffectSkipped(draft, ctx, eventId, target, effectKind, "religion_missing");
                    return;
                }
                TreeSet<String> updated = new TreeSet<>(religion.tags());
                if (add) {
                    updated.add(tag);
                } else {
                    updated.remove(tag);
                }
                draft.religions().put(id, religion.withTags(updated));
            }
        }
    }

    private void applyFlag(
            WorldState draft, TurnContext ctx, EventId eventId, EventTarget target, String flag, boolean set) {
        String effectKind = set ? "set_flag" : "clear_flag";
        switch (target) {
            case EventTarget.World ignored ->
                recordEffectSkipped(draft, ctx, eventId, target, effectKind, "world_scope");
            case EventTarget.Country(CountryId id) -> {
                Country country = draft.countries().get(id);
                if (country == null) {
                    recordEffectSkipped(draft, ctx, eventId, target, effectKind, "country_missing");
                    return;
                }
                if (set) {
                    country.flags().put(flag, ctx.turn());
                } else {
                    country.flags().remove(flag);
                }
            }
            case EventTarget.Province(ProvinceId id) -> {
                Province province = draft.provinces().get(id);
                if (province == null) {
                    recordEffectSkipped(draft, ctx, eventId, target, effectKind, "province_missing");
                    return;
                }
                if (set) {
                    province.flags().put(flag, ctx.turn());
                } else {
                    province.flags().remove(flag);
                }
            }
            case EventTarget.Religion(ReligionId id) -> {
                Religion religion = draft.religions().get(id);
                if (religion == null) {
                    recordEffectSkipped(draft, ctx, eventId, target, effectKind, "religion_missing");
                    return;
                }
                TreeMap<String, Integer> updated = new TreeMap<>(religion.flags());
                if (set) {
                    updated.put(flag, ctx.turn());
                } else {
                    updated.remove(flag);
                }
                draft.religions().put(id, religion.withFlags(updated));
            }
        }
    }

    private void applyCounter(
            WorldState draft, TurnContext ctx, EventId eventId, EventTarget target, String counter, long delta) {
        switch (target) {
            case EventTarget.World ignored ->
                recordEffectSkipped(draft, ctx, eventId, target, "change_counter", "world_scope");
            case EventTarget.Country(CountryId id) -> {
                Country country = draft.countries().get(id);
                if (country == null) {
                    recordEffectSkipped(draft, ctx, eventId, target, "change_counter", "country_missing");
                    return;
                }
                country.counters().put(counter, saturatingAdd(country.counters().getOrDefault(counter, 0L), delta));
            }
            case EventTarget.Province(ProvinceId id) -> {
                Province province = draft.provinces().get(id);
                if (province == null) {
                    recordEffectSkipped(draft, ctx, eventId, target, "change_counter", "province_missing");
                    return;
                }
                province.counters()
                        .put(counter, saturatingAdd(province.counters().getOrDefault(counter, 0L), delta));
            }
            case EventTarget.Religion(ReligionId id) -> {
                Religion religion = draft.religions().get(id);
                if (religion == null) {
                    recordEffectSkipped(draft, ctx, eventId, target, "change_counter", "religion_missing");
                    return;
                }
                TreeMap<String, Long> updated = new TreeMap<>(religion.counters());
                updated.put(counter, saturatingAdd(updated.getOrDefault(counter, 0L), delta));
                draft.religions().put(id, religion.withCounters(updated));
            }
        }
    }

    private void applyCountryModifier(
            WorldState draft,
            TurnContext ctx,
            EventId eventId,
            boolean isGlobal,
            EventTarget target,
            ModifierDef modifierDef,
            int duration,
            boolean inChoicePhase) {
        if (!(target instanceof EventTarget.Country(CountryId id))) {
            recordEffectSkipped(draft, ctx, eventId, target, "add_modifier", "not_country");
            return;
        }
        Country country = draft.countries().get(id);
        if (country == null) {
            recordEffectSkipped(draft, ctx, eventId, target, "add_modifier", "country_missing");
            return;
        }
        country.modifiers()
                .add(createModifier(
                        ctx,
                        eventId,
                        isGlobal ? SourceKind.GLOBAL_EVENT : SourceKind.EVENT,
                        modifierDef,
                        duration,
                        inChoicePhase));
    }

    private void applyGlobalModifier(
            WorldState draft,
            TurnContext ctx,
            EventId eventId,
            ModifierDef modifierDef,
            int duration,
            boolean inChoicePhase) {
        for (Country country : draft.countries().values()) {
            country.modifiers()
                    .add(createModifier(ctx, eventId, SourceKind.GLOBAL_EVENT, modifierDef, duration, inChoicePhase));
        }
    }

    private static Modifier createModifier(
            TurnContext ctx,
            EventId eventId,
            SourceKind sourceKind,
            ModifierDef modifierDef,
            int duration,
            boolean inChoicePhase) {
        Integer expiresAtTurn = null;
        if (duration > 0) {
            // У фазі eventChoices на початку ходу модифікатор діє вже цього ходу; у фазі events наприкінці — з
            // наступного.
            long raw = (long) ctx.turn() + duration - (inChoicePhase ? 1L : 0L);
            expiresAtTurn = (int) Math.min(Integer.MAX_VALUE, raw);
        }
        String modId = "evt_" + eventId.value() + "_" + ctx.nextSeq();
        return modifierDef.toModifier(
                modId, new ModifierSource(sourceKind, eventId.value()), expiresAtTurn, "event." + eventId.value());
    }

    private void applyChangeStat(
            WorldState draft, TurnContext ctx, EventId eventId, EventTarget target, Stat stat, long delta) {
        if (!(target instanceof EventTarget.Country(CountryId countryId))) {
            recordEffectSkipped(draft, ctx, eventId, target, "change_stat", "target_not_country");
            return;
        }
        Country country = draft.countries().get(countryId);
        if (country == null) {
            recordEffectSkipped(draft, ctx, eventId, target, "change_stat", "target_missing");
            return;
        }
        country.addStat(stat, delta);
        if (stat == Stat.GDP) {
            long totalPopK = 0;
            for (Province province : draft.provinces().values()) {
                if (province.owner().equals(Optional.of(countryId))) {
                    totalPopK = Math.addExact(totalPopK, province.populationK());
                }
            }
            country.setGdpPerCapita(EconomyCalculator.gdpPerCapita(country.gdp(), totalPopK));
        }
    }

    private void applyFateTokens(WorldState draft, TurnContext ctx, EventId eventId, EventTarget target, int delta) {
        if (!(target instanceof EventTarget.Country(CountryId id))) {
            recordEffectSkipped(draft, ctx, eventId, target, "fate_tokens", "not_country");
            return;
        }
        Country country = draft.countries().get(id);
        if (country == null) {
            recordEffectSkipped(draft, ctx, eventId, target, "fate_tokens", "country_missing");
            return;
        }
        country.setFateTokens(Math.clamp(country.fateTokens() + delta, 0, FateTokens.MAX));
    }

    private void applyQueueEvent(
            WorldState draft,
            TurnContext ctx,
            EventId currentEventId,
            EventId nextId,
            CountRange delayRange,
            Optional<VarRef> scopeRef,
            EventTarget currentTarget,
            Map<String, EventVar> vars,
            int delayIndex) {
        Optional<EventDef> targetDefOpt = events.event(nextId);
        if (targetDefOpt.isEmpty() || targetDefOpt.get().deprecated()) {
            recordEffectSkipped(draft, ctx, currentEventId, currentTarget, "queue_event", "deprecated_target");
            return;
        }
        EventDef targetDef = targetDefOpt.get();
        Optional<EventTarget> resolvedTarget = resolveEffectTarget(draft, targetDef, scopeRef, currentTarget, vars);
        if (resolvedTarget.isEmpty()) {
            recordEffectSkipped(draft, ctx, currentEventId, currentTarget, "queue_event", "scope_unresolved");
            return;
        }
        int delay = delayRange.min();
        if (delayRange.max() > delayRange.min()) {
            Rng delayRng = eventRng(ctx, currentEventId, currentTarget).fork("delay:" + delayIndex);
            delay = delayRange.min() + delayRng.nextInt(delayRange.max() - delayRange.min() + 1);
        }
        SortedMap<String, EventVar> nextVars = withImplicitScopeVar(targetDef.scope(), resolvedTarget.get(), vars);
        int fireTurn = (int) Math.min(Integer.MAX_VALUE, (long) ctx.turn() + delay);
        draft.eventQueue().add(new QueuedEvent(fireTurn, ctx.nextSeq(), nextId, resolvedTarget.get(), nextVars));
    }

    private void applyTriggerEvent(
            WorldState draft,
            TurnContext ctx,
            EventId currentEventId,
            EventId nextId,
            Optional<VarRef> scopeRef,
            EventTarget currentTarget,
            Map<String, EventVar> vars,
            int depth,
            boolean inChoicePhase) {
        Optional<EventDef> targetDefOpt = events.event(nextId);
        if (targetDefOpt.isEmpty() || targetDefOpt.get().deprecated()) {
            recordEffectSkipped(draft, ctx, currentEventId, currentTarget, "trigger_event", "deprecated_target");
            return;
        }
        EventDef targetDef = targetDefOpt.get();
        Optional<EventTarget> resolvedTarget = resolveEffectTarget(draft, targetDef, scopeRef, currentTarget, vars);
        if (resolvedTarget.isEmpty()) {
            recordEffectSkipped(draft, ctx, currentEventId, currentTarget, "trigger_event", "scope_unresolved");
            return;
        }
        SortedMap<String, EventVar> nextVars = withImplicitScopeVar(targetDef.scope(), resolvedTarget.get(), vars);
        int maxDepth = ctx.content().balance().events().maxChainDepth();
        if (depth >= maxDepth) {
            // ADR 0018: глибше за ліміт — у чергу на наступний рік, щоб уникнути циклів і гарантувати завершення фази.
            draft.eventQueue()
                    .add(new QueuedEvent(ctx.turn() + 1, ctx.nextSeq(), nextId, resolvedTarget.get(), nextVars));
            return;
        }
        if (isEligible(draft, ctx, targetDef, resolvedTarget.get(), nextVars, false)) {
            fire(draft, ctx, targetDef, resolvedTarget.get(), nextVars, List.of(), false, depth + 1, inChoicePhase);
        }
    }

    private void applyEveryProvince(
            WorldState draft,
            TurnContext ctx,
            EventId eventId,
            boolean isGlobal,
            Optional<EventCondition> where,
            List<EffectDef> inner,
            EventTarget target,
            Map<String, EventVar> vars,
            int depth,
            boolean inChoicePhase) {
        List<ProvinceId> candidates = new ArrayList<>();
        if (target instanceof EventTarget.World) {
            candidates.addAll(draft.provinces().keySet());
        } else if (target instanceof EventTarget.Country(CountryId countryId)) {
            for (Province province : draft.provinces().values()) {
                if (province.owner().equals(Optional.of(countryId))) {
                    candidates.add(province.id());
                }
            }
        }
        for (ProvinceId provinceId : candidates) {
            EventTarget provTarget = EventTarget.of(provinceId);
            SortedMap<String, EventVar> innerVars = EventEvaluator.withVar(vars, "province", EventVar.of(provinceId));
            if (where.isEmpty() || evaluator.matches(draft, where.get(), provTarget, innerVars, ctx.turn())) {
                executeEffects(draft, ctx, eventId, isGlobal, inner, provTarget, innerVars, depth, inChoicePhase);
            }
        }
    }

    private Optional<EventTarget> resolveEffectTarget(
            WorldState draft,
            EventDef targetDef,
            Optional<VarRef> scopeRef,
            EventTarget currentTarget,
            Map<String, EventVar> vars) {
        EventTarget resolved;
        if (scopeRef.isPresent()) {
            Optional<EventTarget> fromRef =
                    evaluator.resolveRef(draft, scopeRef.get(), vars).flatMap(EventVar::toTarget);
            if (fromRef.isEmpty()) {
                return Optional.empty();
            }
            resolved = fromRef.get();
        } else if (targetDef.scope() == EventScope.WORLD) {
            resolved = EventTarget.WORLD;
        } else {
            resolved = currentTarget;
        }
        if (resolved.scope() != targetDef.scope() || !evaluator.exists(draft, resolved)) {
            return Optional.empty();
        }
        return Optional.of(resolved);
    }

    private boolean blockedByExclusive(WorldState draft, EventDef event, EventTarget target) {
        TreeSet<EventId> partners = exclusivePartners.get(event.id());
        if (partners == null || partners.isEmpty()) {
            return false;
        }
        for (EventId otherId : partners) {
            EventDef other = events.event(otherId).orElse(null);
            if (other == null) {
                continue;
            }
            if (event.scope() == EventScope.WORLD
                    || other.scope() == EventScope.WORLD
                    || other.scope() != event.scope()) {
                if (draft.hasEventFired(otherId)) {
                    return true;
                }
            } else if (draft.firedRecord(otherId, target).isPresent()) {
                return true;
            }
        }
        return false;
    }

    private static boolean extraordinaryAllowed(WorldState draft, TurnContext ctx) {
        EventBalanceDef balance = ctx.content().balance().events();
        int turn = ctx.turn();
        if (turn < balance.extraordinaryMinTurn()) {
            return false;
        }
        if (draft.lastExtraordinaryTurn().isPresent()
                && turn - draft.lastExtraordinaryTurn().getAsInt() < balance.extraordinaryCooldownYears()) {
            return false;
        }
        for (Country country : draft.countries().values()) {
            if (country.tags().contains(EXTRAORDINARY_TAG)) {
                return false;
            }
        }
        return true;
    }

    private static TreeMap<EventId, TreeSet<EventId>> buildExclusivePartners(EventContent content) {
        TreeMap<EventId, TreeSet<EventId>> map = new TreeMap<>();
        for (EventDef event : content.events().values()) {
            for (EventId other : event.exclusiveWith()) {
                map.computeIfAbsent(event.id(), k -> new TreeSet<>()).add(other);
                map.computeIfAbsent(other, k -> new TreeSet<>()).add(event.id());
            }
        }
        return map;
    }

    private static long saturatingAdd(long a, long b) {
        long r = a + b;
        if (((a ^ r) & (b ^ r)) < 0) {
            return b >= 0 ? Long.MAX_VALUE : Long.MIN_VALUE;
        }
        return r;
    }

    record OutcomeSpin(RollId rollId, EventWheelSectorDef sector) {}
}
