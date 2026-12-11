package kolo.engine.state;

/** Вид будівельного проєкту (GD §8). */
public enum ProjectKind {
    /** Будівля в провінції; займає слот. */
    BUILD,
    /** Розвиток міста на один рівень урбанізації; слота не займає. */
    DEVELOP_CITY
}
