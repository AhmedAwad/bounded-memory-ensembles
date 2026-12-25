package moa.classifiers.meta.bounded;

/** Slot 2: may this frozen leaf be woken now? Leaves are offered most useful first. */
public interface WakeAdmission {
    boolean admit(LeafView frozenLeaf, ForestView f);
}
