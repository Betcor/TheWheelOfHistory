package kolo.engine.content.event;

import java.util.Objects;
import kolo.engine.error.Checks;

/**
 * Тригер події: як вона настає ({@code docs/EVENTS.md §3}).
 */
public sealed interface EventTrigger
        permits EventTrigger.Pool, EventTrigger.Signal, EventTrigger.Queued, EventTrigger.Watch {

    /** Найбільший шанс {@code watch} для надзвичайної події в базисних пунктах ({@code docs/EVENTS.md §8.1}). */
    int MAX_EXTRAORDINARY_WATCH_BP = 50;

    /** Подія з випадкового пулу (внутрішні, глобальні, релігійні). */
    record Pool(EventPool pool) implements EventTrigger {
        public Pool {
            Objects.requireNonNull(pool, "pool");
        }
    }

    /** Реакція на сигнал ігрової системи ({@code on:}). */
    record Signal(EventSignal signal) implements EventTrigger {
        public Signal {
            Objects.requireNonNull(signal, "signal");
        }
    }

    /** Настає лише коли інша подія поставила її в чергу або викликала ({@code queue_event} / {@code trigger_event}). */
    record Queued() implements EventTrigger {}

    /**
     * Спостереження: щороку за виконаних умов крутиться колесо шансу {@code chanceBp / 10 000}.
     *
     * @param chanceBp {@code 1..10 000}
     */
    record Watch(int chanceBp) implements EventTrigger {
        public Watch {
            Checks.inRange("trigger.watch.chance_bp", chanceBp, 1, 10_000);
        }
    }
}
