package moa.classifiers.meta.bounded;

/** Leaves are woken only after a tree was dropped: the one event that frees a large amount of memory for good. */
public final class WakeWhenTreeDropped implements WakeTrigger {
    @Override public boolean wakeNow(boolean treeDropped) { return treeDropped; }
}
