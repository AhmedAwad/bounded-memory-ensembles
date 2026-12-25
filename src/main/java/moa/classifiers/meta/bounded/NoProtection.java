package moa.classifiers.meta.bounded;

/** A woken leaf is treated like any other: it may be frozen again at once. */
public final class NoProtection implements WokenProtection {
    @Override public boolean protectedNow(LeafView leaf) { return false; }
}
