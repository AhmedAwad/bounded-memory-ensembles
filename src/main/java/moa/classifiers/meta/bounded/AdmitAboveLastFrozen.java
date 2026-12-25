package moa.classifiers.meta.bounded;

/** Idea 2: a frozen leaf is woken only if it is more useful than every leaf frozen since the last round of waking.
 *  A leaf at or below that level would be among the first to be frozen again. If nothing was frozen since the last
 *  round, memory is not under pressure and every leaf may be woken. (VFDT: "A leaf can then be reactivated if it
 *  becomes more promising than currently active leaves.") */
public final class AdmitAboveLastFrozen implements WakeAdmission {
    @Override public boolean admit(LeafView frozenLeaf, ForestView f) { return frozenLeaf.usefulness() > f.highestFrozenSinceLastWake(); }
}
