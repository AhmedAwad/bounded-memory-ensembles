package moa.classifiers.meta.bounded;

/** A woken leaf is protected until its first split check, and firmly: growth elsewhere that can wait is postponed rather than freeze it. */
public final class FirmProtection implements WokenProtection {
    @Override public boolean protectedNow(LeafView leaf) { return leaf.woken(); }
    @Override public boolean firm() { return true; }
}
