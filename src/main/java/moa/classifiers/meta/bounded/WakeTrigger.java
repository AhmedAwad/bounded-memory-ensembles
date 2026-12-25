package moa.classifiers.meta.bounded;

/** Slot 6: is a round of waking held now? The base asks after memory was released and at its regular measurements. */
public interface WakeTrigger {
    /** treeDropped: a tree was dropped since the last time the base asked. */
    boolean wakeNow(boolean treeDropped);
}
