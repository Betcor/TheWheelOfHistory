package kolo.engine.system.event;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Optional;
import java.util.SortedMap;
import java.util.TreeSet;
import kolo.engine.content.CountRange;
import kolo.engine.content.EventBalanceDef;
import kolo.engine.content.event.EventContent;
import kolo.engine.content.event.EventDef;
import kolo.engine.content.event.EventId;
import kolo.engine.content.event.EventPool;
import kolo.engine.content.event.EventScope;
import kolo.engine.content.event.EventSignal;
import kolo.engine.content.event.EventTrigger;
import kolo.engine.rng.Rng;
import kolo.engine.state.Country;
import kolo.engine.state.CountryId;
import kolo.engine.state.EventTarget;
import kolo.engine.state.EventVar;
import kolo.engine.state.ProvinceId;
import kolo.engine.state.QueuedEvent;
import kolo.engine.state.ReligionId;
import kolo.engine.state.RollId;
import kolo.engine.state.WorldState;
import kolo.engine.turn.EmittedSignal;
import kolo.engine.turn.TurnContext;
import kolo.engine.turn.TurnPhase;
import kolo.engine.wheel.Advantage;
import kolo.engine.wheel.OutcomeTier;
import kolo.engine.wheel.Sector;
import kolo.engine.wheel.Wheel;
import kolo.engine.wheel.WheelKind;
import kolo.engine.wheel.WheelSpin;

/**
 * Фаза {@code events} (GD §6.2, ADR 0018) у строгому порядку:
 *
 * <ol>
 *   <li>глобальний пул ({@code pool: global}), якщо настав {@code nextGlobalEventTurn}, і колесо інтервалу 3–10 років;
 *   <li>реакції на сигнали систем за рік у порядку {@code (сигнал, область, seq)};
 *   <li>черга відкладених подій із {@code fireTurn <= turn};
 *   <li>спостереження ({@code watch});
 *   <li>внутрішні й релігійні пули держав (за {@code CountryId}) і релігійні пули релігій (за {@code ReligionId}).
 * </ol>
 */
public final class EventsPhase implements TurnPhase {

    @Override
    public void apply(WorldState draft, TurnContext ctx) {
        EventContent content = ctx.content().events();
        if (content.events().isEmpty()) {
            return;
        }
        EventExecutor executor = new EventExecutor(content);
        runGlobalPool(draft, ctx, content, executor);
        runSignals(draft, ctx, content, executor);
        runQueue(draft, ctx, content, executor);
        runWatches(draft, ctx, content, executor);
        runCountryAndReligionPools(draft, ctx, content, executor);
    }

    private static void runGlobalPool(WorldState draft, TurnContext ctx, EventContent content, EventExecutor executor) {
        boolean hasGlobalEvents = false;
        for (EventDef event : content.events().values()) {
            if (!event.deprecated()
                    && event.trigger() instanceof EventTrigger.Pool(EventPool pool)
                    && pool == EventPool.GLOBAL) {
                hasGlobalEvents = true;
                break;
            }
        }
        if (!hasGlobalEvents) {
            return;
        }
        int turn = ctx.turn();
        if (draft.nextGlobalEventTurn().isEmpty()) {
            scheduleNextGlobal(draft, ctx);
            return;
        }
        if (turn < draft.nextGlobalEventTurn().getAsInt()) {
            return;
        }
        spinPool(
                draft,
                ctx,
                content,
                executor,
                EventPool.GLOBAL,
                EventScope.WORLD,
                EventTarget.WORLD,
                EventExecutor.KIND_POOL_GLOBAL,
                ctx.rng().fork("event:pool:global:world"),
                new TreeSet<>());
        scheduleNextGlobal(draft, ctx);
    }

    private static void scheduleNextGlobal(WorldState draft, TurnContext ctx) {
        List<EventBalanceDef.GlobalIntervalDef> entries =
                ctx.content().balance().events().globalInterval();
        List<Sector<Integer>> sectors = new ArrayList<>(entries.size());
        for (EventBalanceDef.GlobalIntervalDef entry : entries) {
            sectors.add(new Sector<>(
                    "years_" + entry.years(), entry.weightBp(), entry.years(), 50, OutcomeTier.PARTIAL, List.of()));
        }
        Rng rng = ctx.rng().fork("event:global_interval");
        WheelSpin<Integer> spin =
                Wheel.spin(rng, EventExecutor.KIND_GLOBAL_INTERVAL, sectors, Advantage.NONE, 0, ctx.turn(), null);
        ctx.recordRoll(spin.record());
        int years = spin.outcome().value();
        draft.setNextGlobalEventTurn(ctx.turn() + years);
    }

    private static void runSignals(WorldState draft, TurnContext ctx, EventContent content, EventExecutor executor) {
        if (ctx.signals().isEmpty()) {
            return;
        }
        List<EmittedSignal> sorted = new ArrayList<>(ctx.signals());
        Collections.sort(sorted);
        for (EmittedSignal emitted : sorted) {
            for (EventDef event : content.events().values()) {
                if (event.deprecated()
                        || !(event.trigger() instanceof EventTrigger.Signal(EventSignal signal))
                        || signal != emitted.signal()) {
                    continue;
                }
                Optional<EventTarget> resolved = resolveSignalTarget(event.scope(), emitted);
                if (resolved.isEmpty()) {
                    continue;
                }
                EventTarget target = resolved.get();
                if (executor.isEligible(draft, ctx, event, target, emitted.vars(), true)) {
                    executor.fire(draft, ctx, event, target, emitted.vars(), List.of(), true, 0, false);
                }
            }
        }
    }

    private static Optional<EventTarget> resolveSignalTarget(EventScope scope, EmittedSignal emitted) {
        if (scope == EventScope.WORLD) {
            return Optional.of(EventTarget.WORLD);
        }
        if (emitted.target().scope() == scope) {
            return Optional.of(emitted.target());
        }
        String varName = scope.implicitVar().orElseThrow();
        EventVar fromVars = emitted.vars().get(varName);
        if (fromVars != null && fromVars.type() == scope.varType().orElseThrow()) {
            return fromVars.toTarget();
        }
        return Optional.empty();
    }

    private static void runQueue(WorldState draft, TurnContext ctx, EventContent content, EventExecutor executor) {
        int turn = ctx.turn();
        int maxWaves = ctx.content().balance().events().maxChainDepth();
        for (int wave = 0; wave <= maxWaves; wave++) {
            List<QueuedEvent> due = new ArrayList<>();
            for (QueuedEvent queued : draft.eventQueue()) {
                if (queued.fireTurn() <= turn) {
                    due.add(queued);
                } else {
                    break;
                }
            }
            if (due.isEmpty()) {
                return;
            }
            for (QueuedEvent queued : due) {
                draft.eventQueue().remove(queued);
            }
            if (wave == maxWaves) {
                // Подальші миттєві постановки в чергу переносяться на наступний рік, щоб гарантувати завершення фази.
                for (QueuedEvent queued : due) {
                    draft.eventQueue()
                            .add(new QueuedEvent(
                                    turn + 1, ctx.nextSeq(), queued.eventId(), queued.target(), queued.vars()));
                }
                return;
            }
            for (QueuedEvent queued : due) {
                Optional<EventDef> eventOpt = content.event(queued.eventId());
                if (eventOpt.isEmpty() || eventOpt.get().deprecated()) {
                    continue;
                }
                EventDef event = eventOpt.get();
                if (!executor.evaluator().exists(draft, queued.target())) {
                    executor.recordEffectSkipped(
                            draft, ctx, event.id(), queued.target(), "queued_event", "target_missing");
                    continue;
                }
                if (executor.isEligible(draft, ctx, event, queued.target(), queued.vars(), false)) {
                    executor.fire(draft, ctx, event, queued.target(), queued.vars(), List.of(), false, wave, false);
                }
            }
        }
    }

    private static void runWatches(WorldState draft, TurnContext ctx, EventContent content, EventExecutor executor) {
        for (EventDef event : content.events().values()) {
            if (event.deprecated() || !(event.trigger() instanceof EventTrigger.Watch(int chanceBp))) {
                continue;
            }
            for (EventTarget target : targetsOf(draft, event.scope())) {
                if (!executor.isEligible(draft, ctx, event, target, Collections.emptySortedMap(), true)) {
                    continue;
                }
                List<Sector<Boolean>> sectors = chanceBp == Wheel.TOTAL_BP
                        ? List.of(new Sector<>(
                                "trigger", Wheel.TOTAL_BP, Boolean.TRUE, 50, OutcomeTier.PARTIAL, List.of()))
                        : List.of(
                                new Sector<>("trigger", chanceBp, Boolean.TRUE, 50, OutcomeTier.PARTIAL, List.of()),
                                new Sector<>(
                                        "none",
                                        Wheel.TOTAL_BP - chanceBp,
                                        Boolean.FALSE,
                                        50,
                                        OutcomeTier.PARTIAL,
                                        List.of()));
                Rng rng = EventExecutor.eventRng(ctx, event.id(), target).fork("watch");
                WheelSpin<Boolean> spin =
                        Wheel.spin(rng, EventExecutor.KIND_WATCH, sectors, Advantage.NONE, 0, ctx.turn(), null);
                if (spin.outcome().value()) {
                    RollId rollId = ctx.recordRoll(spin.record());
                    executor.fire(
                            draft, ctx, event, target, Collections.emptySortedMap(), List.of(rollId), true, 0, false);
                }
            }
        }
    }

    private static void runCountryAndReligionPools(
            WorldState draft, TurnContext ctx, EventContent content, EventExecutor executor) {
        EventBalanceDef balance = ctx.content().balance().events();
        for (CountryId countryId : List.copyOf(draft.countries().keySet())) {
            Country country = draft.countries().get(countryId);
            if (country == null) {
                continue;
            }
            EventTarget target = EventTarget.of(countryId);
            runPoolBatch(
                    draft,
                    ctx,
                    content,
                    executor,
                    EventPool.INTERNAL,
                    EventScope.COUNTRY,
                    target,
                    EventExecutor.KIND_POOL_INTERNAL,
                    balance.internalPerYear());
            if (country.religion().isPresent()) {
                runPoolBatch(
                        draft,
                        ctx,
                        content,
                        executor,
                        EventPool.RELIGION,
                        EventScope.COUNTRY,
                        target,
                        EventExecutor.KIND_POOL_RELIGION,
                        balance.religionPerYear());
            }
        }
        for (ReligionId religionId : List.copyOf(draft.religions().keySet())) {
            EventTarget target = EventTarget.of(religionId);
            runPoolBatch(
                    draft,
                    ctx,
                    content,
                    executor,
                    EventPool.RELIGION,
                    EventScope.RELIGION,
                    target,
                    EventExecutor.KIND_POOL_RELIGION,
                    balance.religionPerYear());
        }
    }

    private static void runPoolBatch(
            WorldState draft,
            TurnContext ctx,
            EventContent content,
            EventExecutor executor,
            EventPool pool,
            EventScope scope,
            EventTarget target,
            WheelKind wheelKind,
            CountRange countRange) {
        if (countRange.max() == 0) {
            return;
        }
        Rng baseRng = ctx.rng().fork("event:pool:" + pool.key() + ":" + target.key());
        int count = countRange.min();
        if (countRange.max() > countRange.min()) {
            count = countRange.min() + baseRng.fork("count").nextInt(countRange.max() - countRange.min() + 1);
        }
        TreeSet<EventId> pickedThisTurn = new TreeSet<>();
        for (int i = 0; i < count; i++) {
            boolean fired = spinPool(
                    draft,
                    ctx,
                    content,
                    executor,
                    pool,
                    scope,
                    target,
                    wheelKind,
                    baseRng.fork("spin_" + i),
                    pickedThisTurn);
            if (!fired) {
                break;
            }
        }
    }

    private static boolean spinPool(
            WorldState draft,
            TurnContext ctx,
            EventContent content,
            EventExecutor executor,
            EventPool pool,
            EventScope scope,
            EventTarget target,
            WheelKind wheelKind,
            Rng rng,
            TreeSet<EventId> pickedThisTurn) {
        var tags = executor.evaluator().tagsOf(draft, target);
        List<Sector<EventDef>> sectors = new ArrayList<>();
        for (EventDef event : content.events().values()) {
            if (event.deprecated()
                    || event.scope() != scope
                    || !(event.trigger() instanceof EventTrigger.Pool(EventPool eventPool))
                    || eventPool != pool
                    || pickedThisTurn.contains(event.id())) {
                continue;
            }
            int weight = event.weightFor(tags);
            if (weight <= 0) {
                continue;
            }
            if (executor.isEligible(draft, ctx, event, target, Collections.emptySortedMap(), false)) {
                sectors.add(new Sector<>(event.id().value(), weight, event, 50, OutcomeTier.PARTIAL, List.of()));
            }
        }
        if (sectors.isEmpty()) {
            return false;
        }
        WheelSpin<EventDef> spin = Wheel.spin(rng, wheelKind, sectors, Advantage.NONE, 0, ctx.turn(), null);
        RollId rollId = ctx.recordRoll(spin.record());
        EventDef chosen = spin.outcome().value();
        pickedThisTurn.add(chosen.id());
        SortedMap<String, EventVar> vars =
                EventExecutor.withImplicitScopeVar(scope, target, Collections.emptySortedMap());
        executor.fire(draft, ctx, chosen, target, vars, List.of(rollId), false, 0, false);
        return true;
    }

    private static List<EventTarget> targetsOf(WorldState draft, EventScope scope) {
        return switch (scope) {
            case WORLD -> List.of(EventTarget.WORLD);
            case COUNTRY -> {
                List<EventTarget> list = new ArrayList<>(draft.countries().size());
                for (CountryId id : draft.countries().keySet()) {
                    list.add(EventTarget.of(id));
                }
                yield list;
            }
            case PROVINCE -> {
                List<EventTarget> list = new ArrayList<>(draft.provinces().size());
                for (ProvinceId id : draft.provinces().keySet()) {
                    list.add(EventTarget.of(id));
                }
                yield list;
            }
            case RELIGION -> {
                List<EventTarget> list = new ArrayList<>(draft.religions().size());
                for (ReligionId id : draft.religions().keySet()) {
                    list.add(EventTarget.of(id));
                }
                yield list;
            }
        };
    }
}
