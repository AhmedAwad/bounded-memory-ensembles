package moa.classifiers.meta.bounded;

/** Every frozen leaf may be woken, most useful first, while memory is free. */
public final class AdmitAll implements WakeAdmission {
    @Override public boolean admit(LeafView frozenLeaf, ForestView f) { return true; }
}
