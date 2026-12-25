package moa.classifiers.meta.bounded;

/** A woken leaf is protected until it has seen one grace period of weight since its last split check. */
public final class ProtectForGracePeriod implements WokenProtection {
    @Override public boolean protectedNow(LeafView leaf) { return leaf.woken() && leaf.weightSinceSplitCheck() < leaf.gracePeriod(); }
}
