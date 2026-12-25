package moa.classifiers.meta.bounded;

/** Slot 5: the two levels, as fractions of the budget. Freezing frees memory down to low(); waking starts at or below low() and fills up to high(). */
public interface Levels {
    double low();
    double high();
    /** Bytes kept free when waking, on top of the levels. */
    default double keptFree(ForestView f) { return 0; }
    /** A leaf was woken. */
    default void woken() { }
    /** A leaf that had been woken was split. */
    default void wokenThenSplit() { }
    /** A leaf that had been woken was frozen again; beforeFirstCheck: before it reached a split check. */
    default void wokenThenFrozen(boolean beforeFirstCheck) { }
}
