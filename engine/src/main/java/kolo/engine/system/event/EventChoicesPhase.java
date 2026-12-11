package kolo.engine.system.event;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.TreeMap;
import kolo.engine.content.event.EventChoiceDef;
import kolo.engine.content.event.EventChoiceId;
import kolo.engine.content.event.EventContent;
import kolo.engine.content.event.EventDef;
import kolo.engine.content.event.EventPool;
import kolo.engine.content.event.EventTrigger;
import kolo.engine.content.event.EventVisibility;
import kolo.engine.content.event.EventWheelDef;
import kolo.engine.order.Order;
import kolo.engine.rng.Rng;
import kolo.engine.state.ControlType;
import kolo.engine.state.Country;
import kolo.engine.state.CountryId;
import kolo.engine.state.EventInstanceId;
import kolo.engine.state.EventTarget;
import kolo.engine.state.PendingEventChoice;
import kolo.engine.state.RollId;
import kolo.engine.state.WorldState;
import kolo.engine.turn.GameEvent;
import kolo.engine.turn.TurnContext;
import kolo.engine.turn.TurnPhase;
import kolo.engine.wheel.Advantage;
import kolo.engine.wheel.OutcomeTier;
import kolo.engine.wheel.Sector;
import kolo.engine.wheel.Wheel;
import kolo.engine.wheel.WheelSpin;

/**
 * Фаза {@code eventChoices} (одразу після {@code revalidateOrders}, GD §6.2, §26.4, ADR 0018): перевіряє накази
 * {@link Order.EventChoice}, видає {@link GameEvent#TYPE_ORDER_FAILED} для недійсних, обирає варіант за замовчуванням
 * для гравців без наказу й колесом за {@code ai_weight} для NPC, списує ціну, застосовує ефекти й крутить колеса
 * наслідків.
 */
public final class EventChoicesPhase implements TurnPhase {

    @Override
    public void apply(WorldState draft, TurnContext ctx) {
        EventContent content = ctx.content().events();
        EventExecutor executor = new EventExecutor(content);
        EventEvaluator evaluator = executor.evaluator();

        TreeMap<EventInstanceId, EventChoiceDef> accepted = validateOrders(draft, ctx, content, evaluator);

        List<PendingEventChoice> due = List.copyOf(draft.pendingChoices().values());
        for (PendingEventChoice pending : due) {
            draft.pendingChoices().remove(pending.id());
            Optional<EventDef> eventOpt = content.event(pending.eventId());
            if (eventOpt.isEmpty() || eventOpt.get().deprecated()) {
                executor.recordEffectSkipped(
                        draft, ctx, pending.eventId(), pending.target(), "event_choice", "deprecated_target");
                continue;
            }
            EventDef event = eventOpt.get();
            if (!evaluator.exists(draft, pending.target())) {
                executor.recordEffectSkipped(
                        draft, ctx, event.id(), pending.target(), "event_choice", "target_missing");
                continue;
            }

            Country chooserCountry =
                    pending.chooser().map(id -> draft.countries().get(id)).orElse(null);

            EventChoiceDef chosen;
            String source;
            EventChoiceDef fromOrder = accepted.get(pending.id());
            if (fromOrder != null) {
                chosen = fromOrder;
                source = "player";
            } else if (chooserCountry != null && chooserCountry.control() == ControlType.NPC) {
                chosen = pickForNpc(draft, ctx, evaluator, event, pending, chooserCountry);
                source = "ai";
            } else {
                chosen = defaultChoice(event);
                source = "default";
            }

            if (chooserCountry != null && !chosen.cost().isZero()) {
                EventExecutor.payCost(chooserCountry, chosen.cost());
            }

            boolean isGlobal = event.trigger() instanceof EventTrigger.Pool(EventPool pool) && pool == EventPool.GLOBAL;
            executor.executeEffects(
                    draft, ctx, event.id(), isGlobal, chosen.effects(), pending.target(), pending.vars(), 0, true);

            List<RollId> rollIds = new ArrayList<>();
            String outcomeSectorId = null;
            if (chosen.outcomeWheel().isPresent()) {
                EventWheelDef wheelDef =
                        content.wheel(chosen.outcomeWheel().get()).orElse(null);
                if (wheelDef != null) {
                    EventExecutor.OutcomeSpin outcome = executor.spinOutcomeWheel(
                            draft,
                            ctx,
                            event.id(),
                            wheelDef,
                            pending.target(),
                            "outcome:" + pending.id().value());
                    rollIds.add(outcome.rollId());
                    outcomeSectorId = outcome.sector().id();
                    executor.executeEffects(
                            draft,
                            ctx,
                            event.id(),
                            isGlobal,
                            outcome.sector().effects(),
                            pending.target(),
                            pending.vars(),
                            0,
                            true);
                }
            }

            TreeMap<String, String> data = new TreeMap<>();
            data.put("event_instance_id", pending.id().value());
            data.put("event_id", event.id().value());
            data.put("choice_id", chosen.id().value());
            data.put("choice_source", source);
            if (outcomeSectorId != null) {
                data.put("outcome_sector", outcomeSectorId);
            }
            ctx.addEvent(new GameEvent(
                    ctx.nextEventId(),
                    ctx.turn(),
                    null,
                    GameEvent.TYPE_EVENT_CHOICE_RESOLVED,
                    event.visibility(),
                    evaluator.actorsOf(draft, pending.target(), pending.vars()),
                    Optional.of(pending.target()),
                    data,
                    rollIds,
                    event.importance(),
                    List.of()));
        }
    }

    private static TreeMap<EventInstanceId, EventChoiceDef> validateOrders(
            WorldState draft, TurnContext ctx, EventContent content, EventEvaluator evaluator) {
        TreeMap<EventInstanceId, EventChoiceDef> accepted = new TreeMap<>();
        TreeMap<CountryId, Long> committedTreasury = new TreeMap<>();
        TreeMap<CountryId, Integer> committedTokens = new TreeMap<>();
        for (Map.Entry<CountryId, List<Order>> entry : ctx.orders().entrySet()) {
            CountryId countryId = entry.getKey();
            Country country = draft.countries().get(countryId);
            for (Order order : entry.getValue()) {
                if (!(order instanceof Order.EventChoice(EventInstanceId instanceId, EventChoiceId choiceId))) {
                    continue;
                }
                PendingEventChoice pending = draft.pendingChoices().get(instanceId);
                if (pending == null) {
                    orderFailed(ctx, countryId, instanceId, choiceId, "unknown_event");
                    continue;
                }
                if (country == null || !pending.chooser().equals(Optional.of(countryId))) {
                    orderFailed(ctx, countryId, instanceId, choiceId, "not_owner");
                    continue;
                }
                if (accepted.containsKey(instanceId)) {
                    orderFailed(ctx, countryId, instanceId, choiceId, "duplicate_choice");
                    continue;
                }
                Optional<EventDef> eventOpt = content.event(pending.eventId());
                if (eventOpt.isEmpty() || eventOpt.get().deprecated()) {
                    orderFailed(ctx, countryId, instanceId, choiceId, "unknown_choice");
                    continue;
                }
                EventChoiceDef choice = findChoice(eventOpt.get(), choiceId);
                if (choice == null) {
                    orderFailed(ctx, countryId, instanceId, choiceId, "unknown_choice");
                    continue;
                }
                if (choice.requires().isPresent()
                        && !evaluator.matches(
                                draft, choice.requires().get(), pending.target(), pending.vars(), ctx.turn())) {
                    orderFailed(ctx, countryId, instanceId, choiceId, "requires_not_met");
                    continue;
                }
                long usedTreasury = committedTreasury.getOrDefault(countryId, 0L);
                int usedTokens = committedTokens.getOrDefault(countryId, 0);
                if (country.treasury() - usedTreasury < choice.cost().treasury()
                        || country.fateTokens() - usedTokens < choice.cost().fateTokens()) {
                    orderFailed(ctx, countryId, instanceId, choiceId, "insufficient_cost");
                    continue;
                }
                committedTreasury.put(countryId, usedTreasury + choice.cost().treasury());
                committedTokens.put(countryId, usedTokens + choice.cost().fateTokens());
                accepted.put(instanceId, choice);
            }
        }
        return accepted;
    }

    private static EventChoiceDef pickForNpc(
            WorldState draft,
            TurnContext ctx,
            EventEvaluator evaluator,
            EventDef event,
            PendingEventChoice pending,
            Country country) {
        List<Sector<EventChoiceDef>> available = new ArrayList<>();
        for (EventChoiceDef choice : event.choices()) {
            boolean ok = (choice.requires().isEmpty()
                            || evaluator.matches(
                                    draft, choice.requires().get(), pending.target(), pending.vars(), ctx.turn()))
                    && EventExecutor.canAfford(country, choice.cost());
            if (ok) {
                available.add(new Sector<>(
                        choice.id().value(), choice.aiWeight(), choice, 50, OutcomeTier.PARTIAL, List.of()));
            }
        }
        if (available.isEmpty()) {
            return defaultChoice(event);
        }
        if (available.size() == 1) {
            return available.getFirst().value();
        }
        Rng rng = EventExecutor.eventRng(ctx, event.id(), pending.target())
                .fork("ai_choice:" + pending.id().value());
        WheelSpin<EventChoiceDef> spin =
                Wheel.spin(rng, EventExecutor.KIND_AI_CHOICE, available, Advantage.NONE, 0, ctx.turn(), null);
        return spin.outcome().value();
    }

    private static EventChoiceDef findChoice(EventDef event, EventChoiceId id) {
        for (EventChoiceDef choice : event.choices()) {
            if (choice.id().equals(id)) {
                return choice;
            }
        }
        return null;
    }

    private static EventChoiceDef defaultChoice(EventDef event) {
        for (EventChoiceDef choice : event.choices()) {
            if (choice.isDefault()) {
                return choice;
            }
        }
        return event.choices().getFirst();
    }

    private static void orderFailed(
            TurnContext ctx, CountryId countryId, EventInstanceId instanceId, EventChoiceId choiceId, String reason) {
        TreeMap<String, String> data = new TreeMap<>();
        data.put("order_type", "event_choice");
        data.put("country_id", countryId.value());
        data.put("event_instance_id", instanceId.value());
        data.put("choice_id", choiceId.value());
        data.put("reason", reason);
        ctx.addEvent(new GameEvent(
                ctx.nextEventId(),
                ctx.turn(),
                null,
                GameEvent.TYPE_ORDER_FAILED,
                EventVisibility.INVOLVED,
                List.of(countryId),
                Optional.of(EventTarget.of(countryId)),
                data,
                List.of(),
                1,
                List.of()));
    }
}
