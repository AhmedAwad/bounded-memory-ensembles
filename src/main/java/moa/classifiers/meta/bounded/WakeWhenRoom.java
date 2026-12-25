package moa.classifiers.meta.bounded;

/** A round of waking is held whenever the base asks: after a tree is dropped and at every regular measurement. */
public final class WakeWhenRoom implements WakeTrigger {
    @Override public boolean wakeNow(boolean treeDropped) { return true; }
}
