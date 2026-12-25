package moa.classifiers.meta.bounded;

import moa.classifiers.trees.HoeffdingTree;

/** What the bounded StatStore needs from a tree. */
public interface BoundedTree {
    HoeffdingTree.FoundNode[] learningNodes();
    long freeze(HoeffdingTree.FoundNode f);        // deactivate (MOA); returns the store entries released
    Object wake(HoeffdingTree.FoundNode f);        // activate (MOA); returns the new active leaf
    double[] wakeStats();                          // {observer bytes of active leaves beyond LEAF0, number of active leaves}: one walk
    double wakeCost(double[] st);                  // expected bytes of waking one leaf from those stats (estimate; every real allocation is checked anyway)
    double extraOf(Object activeLeaf);             // observer bytes of one active leaf beyond LEAF0 (to update the stats after a wake)
    default double wakeCost() { return wakeCost(wakeStats()); }
    Object detachRoot();                           // for measuring the model without its nodes
    void reattachRoot(Object root);
    Object root();                                 // for walking the tree without listing its leaves
    long freedByFreezing(Object activeLeaf);       // bytes the ledger gets back if this leaf is frozen
    void sharedGrew(long bytes);                   // arrays shared by all leaves of the model came into use
    int attrsPerLeaf();                            // attributes a leaf observes; negative: all
    void frozenGrew(long bytes);                   // a frozen leaf counted a class it had not seen: it is that much larger
    void statsGrow(long bytes);                    // the learning leaf needs this many more bytes for its statistics: make room, then charge
    void releaseAll();                             // the tree is gone: mark all its observers dead
}
