package kolo.engine.content.event;

/** Пул випадкових подій, з якого крутиться колесо (GD §26.2). */
public enum EventPool {
    INTERNAL("internal"),
    GLOBAL("global"),
    RELIGION("religion");

    private final String key;

    EventPool(String key) {
        this.key = key;
    }

    /** Ключ у YAML. */
    public String key() {
        return key;
    }

    /** Чи сумісний пул із зазначеною областю події. */
    public boolean allows(EventScope scope) {
        return switch (this) {
            case INTERNAL -> scope == EventScope.COUNTRY;
            case GLOBAL -> scope == EventScope.WORLD;
            case RELIGION -> scope == EventScope.COUNTRY || scope == EventScope.RELIGION;
        };
    }
}
