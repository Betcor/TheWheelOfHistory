package kolo.engine.content.event;

import java.util.List;
import java.util.Objects;
import java.util.Optional;
import kolo.engine.content.CountRange;
import kolo.engine.content.ModifierDef;
import kolo.engine.error.Checks;
import kolo.engine.error.ErrorCode;
import kolo.engine.error.ErrorDetails;
import kolo.engine.error.ValidationException;
import kolo.engine.state.FateTokens;
import kolo.engine.state.Stat;

/**
 * Ефект події: типізований запис із закритого словника (ADR 0018, {@code docs/EVENTS.md §6}).
 *
 * <p>Нові ефекти додаються разом із системами гри, які вони змінюють; невідомий ефект у YAML — помилка завантаження.
 */
public sealed interface EffectDef
        permits EffectDef.AddTag,
                EffectDef.RemoveTag,
                EffectDef.SetFlag,
                EffectDef.ClearFlag,
                EffectDef.SetWorldFlag,
                EffectDef.ClearWorldFlag,
                EffectDef.ChangeCounter,
                EffectDef.ChangeWorldCounter,
                EffectDef.AddModifier,
                EffectDef.GlobalModifier,
                EffectDef.ChangeStat,
                EffectDef.ChangeFateTokens,
                EffectDef.QueueEvent,
                EffectDef.TriggerEvent,
                EffectDef.EveryCountry,
                EffectDef.EveryProvince {

    record AddTag(String tag) implements EffectDef {
        public AddTag {
            Checks.snakeCase("effect.add_tag", tag);
        }
    }

    record RemoveTag(String tag) implements EffectDef {
        public RemoveTag {
            Checks.snakeCase("effect.remove_tag", tag);
        }
    }

    record SetFlag(String flag) implements EffectDef {
        public SetFlag {
            Checks.snakeCase("effect.set_flag", flag);
        }
    }

    record ClearFlag(String flag) implements EffectDef {
        public ClearFlag {
            Checks.snakeCase("effect.clear_flag", flag);
        }
    }

    record SetWorldFlag(String flag) implements EffectDef {
        public SetWorldFlag {
            Checks.snakeCase("effect.set_world_flag", flag);
        }
    }

    record ClearWorldFlag(String flag) implements EffectDef {
        public ClearWorldFlag {
            Checks.snakeCase("effect.clear_world_flag", flag);
        }
    }

    record ChangeCounter(String counter, long delta) implements EffectDef {
        public ChangeCounter {
            Checks.snakeCase("effect.change_counter", counter);
            if (delta == 0) {
                throw new ValidationException(
                        ErrorCode.VALUE_OUT_OF_RANGE,
                        ErrorDetails.of("field", "effect.change_counter.delta", "value", 0));
            }
        }
    }

    record ChangeWorldCounter(String counter, long delta) implements EffectDef {
        public ChangeWorldCounter {
            Checks.snakeCase("effect.change_world_counter", counter);
            if (delta == 0) {
                throw new ValidationException(
                        ErrorCode.VALUE_OUT_OF_RANGE,
                        ErrorDetails.of("field", "effect.change_world_counter.delta", "value", 0));
            }
        }
    }

    /**
     * Додає модифікатор державі області.
     *
     * @param duration тривалість у роках ({@code 0} — постійний)
     */
    record AddModifier(ModifierDef modifier, int duration) implements EffectDef {
        public AddModifier {
            Objects.requireNonNull(modifier, "modifier");
            Checks.inRange("effect.add_modifier.duration", duration, 0, Integer.MAX_VALUE);
        }
    }

    /**
     * Додає модифікатор усім державам світу.
     *
     * @param duration тривалість у роках ({@code 0} — постійний)
     */
    record GlobalModifier(ModifierDef modifier, int duration) implements EffectDef {
        public GlobalModifier {
            Objects.requireNonNull(modifier, "modifier");
            Checks.inRange("effect.global_modifier.duration", duration, 0, Integer.MAX_VALUE);
        }
    }

    /**
     * Разова зміна базового значення показника держави (обрізається до меж показника під час виконання).
     *
     * @param stat показник держави
     * @param delta ненульова зміна
     */
    record ChangeStat(Stat stat, long delta) implements EffectDef {
        public ChangeStat {
            Objects.requireNonNull(stat, "stat");
            if (delta == 0) {
                throw new ValidationException(
                        ErrorCode.VALUE_OUT_OF_RANGE, ErrorDetails.of("field", "effect.change_stat.delta", "value", 0));
            }
        }
    }

    /**
     * Додає або забирає жетони долі держави (обмеження {@code 0..}{@value FateTokens#MAX} діє під час виконання).
     *
     * @param delta ненульова зміна в межах {@code -FateTokens.MAX..FateTokens.MAX}
     */
    record ChangeFateTokens(int delta) implements EffectDef {
        public ChangeFateTokens {
            Checks.inRange("effect.fate_tokens", delta, -FateTokens.MAX, FateTokens.MAX);
            if (delta == 0) {
                throw new ValidationException(
                        ErrorCode.VALUE_OUT_OF_RANGE, ErrorDetails.of("field", "effect.fate_tokens", "value", 0));
            }
        }
    }

    /**
     * Ставить іншу подію в чергу через {@code delay} років.
     *
     * @param scope необов'язкове посилання на змінну цільової області; порожньо — поточна область (або світ)
     */
    record QueueEvent(EventId eventId, CountRange delay, Optional<VarRef> scope) implements EffectDef {
        public QueueEvent {
            Objects.requireNonNull(eventId, "eventId");
            Objects.requireNonNull(delay, "delay");
            Objects.requireNonNull(scope, "scope");
        }
    }

    /**
     * Негайно запускає іншу подію того ж року (з обмеженням глибини під час виконання).
     *
     * @param scope необов'язкове посилання на змінну цільової області; порожньо — поточна область (або світ)
     */
    record TriggerEvent(EventId eventId, Optional<VarRef> scope) implements EffectDef {
        public TriggerEvent {
            Objects.requireNonNull(eventId, "eventId");
            Objects.requireNonNull(scope, "scope");
        }
    }

    /** Застосовує {@code effects} до кожної держави, що задовольняє {@code where} (або до всіх). */
    record EveryCountry(Optional<EventCondition> where, List<EffectDef> effects) implements EffectDef {
        public EveryCountry {
            Objects.requireNonNull(where, "where");
            effects = nonEmpty("effect.every_country.effects", effects);
        }
    }

    /** Застосовує {@code effects} до кожної провінції області (або світу), що задовольняє {@code where}. */
    record EveryProvince(Optional<EventCondition> where, List<EffectDef> effects) implements EffectDef {
        public EveryProvince {
            Objects.requireNonNull(where, "where");
            effects = nonEmpty("effect.every_province.effects", effects);
        }
    }

    private static List<EffectDef> nonEmpty(String field, List<EffectDef> effects) {
        Objects.requireNonNull(effects, field);
        if (effects.isEmpty()) {
            throw new ValidationException(ErrorCode.EMPTY_COLLECTION, ErrorDetails.of("field", field));
        }
        return List.copyOf(effects);
    }
}
