package kolo.engine.content.event;

import java.util.Optional;

/** Область дії події: для кого вона настає і до чого прив'язані локальні перевірки й ефекти. */
public enum EventScope {
    WORLD("world", null, null),
    COUNTRY("country", "country", VarType.COUNTRY),
    PROVINCE("province", "province", VarType.PROVINCE),
    RELIGION("religion", "religion", VarType.RELIGION);

    private final String key;
    private final String implicitVar;
    private final VarType varType;

    EventScope(String key, String implicitVar, VarType varType) {
        this.key = key;
        this.implicitVar = implicitVar;
        this.varType = varType;
    }

    /** Ключ у YAML. */
    public String key() {
        return key;
    }

    /** Неявна змінна області (напр. {@code country} для {@link #COUNTRY}); порожньо для {@link #WORLD}. */
    public Optional<String> implicitVar() {
        return Optional.ofNullable(implicitVar);
    }

    /** Тип змінної цієї області; порожньо для {@link #WORLD}. */
    public Optional<VarType> varType() {
        return Optional.ofNullable(varType);
    }
}
