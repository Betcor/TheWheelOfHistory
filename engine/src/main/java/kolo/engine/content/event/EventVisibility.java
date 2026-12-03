package kolo.engine.content.event;

/** Видимість події для інших гравців (GD §16, §26.1). */
public enum EventVisibility {
    PUBLIC("public"),
    INVOLVED("involved"),
    SECRET("secret");

    private final String key;

    EventVisibility(String key) {
        this.key = key;
    }

    /** Ключ у YAML. */
    public String key() {
        return key;
    }
}
