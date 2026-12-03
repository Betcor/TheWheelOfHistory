package kolo.engine.content.event;

/** Обмеження на повторюваність події: необмежено, раз на область або раз на весь світ. */
public enum EventOnce {
    /** Може повторюватися (з урахуванням {@code cooldown}). */
    NONE,
    /** Щонайбільше раз на область ({@code once: true}). */
    SCOPE,
    /** Щонайбільше раз на весь світ ({@code once: world}). */
    WORLD
}
