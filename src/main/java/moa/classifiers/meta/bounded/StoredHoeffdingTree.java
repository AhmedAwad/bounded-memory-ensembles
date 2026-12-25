package moa.classifiers.meta.bounded;

import java.util.Arrays;
import java.util.HashSet;
import java.util.Set;
import com.github.javacliparser.IntOption;
import com.yahoo.labs.samoa.instances.Instance;
import moa.classifiers.core.AttributeSplitSuggestion;
import moa.classifiers.core.attributeclassobservers.AttributeClassObserver;
import moa.classifiers.core.splitcriteria.SplitCriterion;
import moa.classifiers.trees.HoeffdingTree;
import moa.classifiers.trees.HoeffdingTree;
import moa.core.AutoExpandVector;
import moa.core.SizeOf;

/**
 * Stock MOA HoeffdingTree. Changes: (1) its attribute observers keep their numbers in a shared StatStore, freed when the leaf or
 * tree is gone; (2) bounded mode: every allocation the tree makes is charged to the store's ledger at its real size
 * (unit sizes measured once with SizeOf), and checked first: a split, a leaf for an unseen branch, an observer.
 * trainOnInstanceImpl and attemptToSplit are MOA's code verbatim plus those checks (and a check that the leaf is still
 * attached, since the forest may freeze it while it learns).
 */
public class StoredHoeffdingTree extends HoeffdingTree implements BoundedTree {
    private static final long serialVersionUID = 1L;
    public IntOption storeIdOption = new IntOption("storeId", 'Z', "Id of the shared StatStore.", 0, 0, Integer.MAX_VALUE);
    public int treeKey = -1;
    transient boolean criterionCounted = false;   // not copied with the tree: a copy checks for itself
    /** Size of this tree object without its nodes. */
    long frameBytes() { Node r = this.treeRoot; this.treeRoot = null; try { return moa.core.SizeOf.fullSizeOf(this); } finally { this.treeRoot = r; } }
    transient LearningNode current;   // the leaf learning now: observers it creates are charged to it

    StatStore store() { return StatStore.get(this.storeIdOption.getValue()); }
    boolean bounded() { return store().bounded; }

    int key() {
        if (this.treeKey < 0) { StatStore s = store(); this.treeKey = s.newTree(false, this.gracePeriodOption.getValue());
            StatStore.TreeRec r = s.trees.get(this.treeKey); r.tree = this;
            if (s.bounded) { s.treesRegistered++; s.memberAdded();   // a member may have been created: the fixed part is brought up to date (it makes room if needed)
                double need = Math.max(LEAF0, 0); if (!s.fits(need)) { s.cause = 2; s.makeRoom(need, Double.POSITIVE_INFINITY); } s.site = "new_tree"; s.noteCommitted(); s.site = "other"; } }
        return this.treeKey;
    }

    // ---- unit sizes, measured once with SizeOf of fresh objects ----
    public static long LEAF0 = -1, INACTIVE = -1, NUM_OBS = -1, NOM_OBS = -1; static int NATT = -1, NCLS = -1;
    void units() {
        if (NUM_OBS >= 0) return;
        StoredNumericObserver on = new StoredNumericObserver(0, -1); on.classSlots = NCLS; NUM_OBS = SizeOf.fullSizeOf(on);
        StoredNominalObserver oc = new StoredNominalObserver(0, -1); oc.present = new boolean[NCLS]; oc.numValues = new int[NCLS]; oc.sum = new double[NCLS]; NOM_OBS = SizeOf.fullSizeOf(oc);
        INACTIVE = SizeOf.fullSizeOf(new InactiveLearningNode(new double[NCLS]));
    }
    /** Bytes a leaf allocates with its first observer: MOA's observer vector (bounded for ArrayList growth) and, in ARF, the subspace list. */
    long firstCost() { return 16 + 24 + 12L * (NATT + 1) + (false ? 16 + 4L * subspace() : 0); }
    int subspace() { try { return ((IntOption) getClass().getField("subspaceSizeOption").get(this)).getValue(); } catch (Exception e) { return NATT; } }
    static int nObs(ActiveLearningNode n) { AutoExpandVector<AttributeClassObserver> v = observers(n); int k = 0; if (v != null) for (AttributeClassObserver o : v) if (o != null) k++; return k; }
    /** What this leaf has been charged: recomputed from its objects, so no per-leaf record is kept. */
    long charged(ActiveLearningNode n) {
        if (true) return LEAF0 + ((LeafBlock) (Object) observers(n)).bytes();
        AutoExpandVector<AttributeClassObserver> v = observers(n); long c = LEAF0; boolean any = false;
        if (v != null) for (AttributeClassObserver o : v) { if (o instanceof StoredNumericObserver && ((StoredNumericObserver) o).charged) { c += NUM_OBS; any = true; } else if (o instanceof StoredNominalObserver && ((StoredNominalObserver) o).charged) { c += NOM_OBS; any = true; } }
        return any ? c + firstCost() : c;
    }
    @Override public double[] wakeStats() {
        long obs = 0; int act = 0; for (FoundNode f : findLearningNodes()) if (f.node instanceof ActiveLearningNode) { obs += charged((ActiveLearningNode) f.node) - LEAF0; act++; }
        return new double[]{obs, act};
    }
    @Override public double wakeCost(double[] st) {
        long obs = (long) st[0]; int act = (int) st[1];
        return LEAF0 - INACTIVE + (act > 0 ? (double) obs / act : firstCost() + (double) NATT * Math.max(NUM_OBS, NOM_OBS));
    }
    @Override public double extraOf(Object n) { return n instanceof ActiveLearningNode ? charged((ActiveLearningNode) n) - LEAF0 : 0; }

    AttributeClassObserver observer(AttributeClassObserver o, long unit) {
        if (!bounded()) return o;
        StatStore s = store(); LearningNode leaf = this.current;
        if (!(leaf instanceof ActiveLearningNode)) { dead(o); return o; }   // the leaf was frozen while learning: it is detached and its observers are never used
        long cost = unit + (nObsCharged((ActiveLearningNode) leaf) == 0 ? firstCost() : 0);
        if (!s.fits(cost)) { s.cause = 1; s.makeRoom(cost, Double.POSITIVE_INFINITY); }
        if (this.current == null) { s.refusedLeaves++; dead(o); return o; }   // the leaf itself was frozen: it is detached, the observer is never used
        if (!s.fits(cost)) {   // nothing left to freeze: the observer gets no statistics, but MOA keeps the object in the live leaf, so it is charged
            s.refusedLeaves++; s.refusedCharged++; dead(o); s.charge(key(), cost, "refused_observer"); mark(o); return o; }   // (leak fix 2026-12-15; released with the leaf as any charged observer)
        s.charge(key(), cost, "observer"); mark(o); s.observersCharged++; return o;
    }
    static int nObsCharged(ActiveLearningNode n) { AutoExpandVector<AttributeClassObserver> v = observers(n); int k = 0; if (v != null) for (AttributeClassObserver o : v)
        if ((o instanceof StoredNumericObserver && ((StoredNumericObserver) o).charged) || (o instanceof StoredNominalObserver && ((StoredNominalObserver) o).charged)) k++; return k; }
    static void mark(AttributeClassObserver o) { if (o instanceof StoredNumericObserver) ((StoredNumericObserver) o).charged = true; else ((StoredNominalObserver) o).charged = true; }
    static void dead(AttributeClassObserver o) { if (o instanceof StoredNumericObserver) ((StoredNumericObserver) o).dead = true; else ((StoredNominalObserver) o).dead = true; }

    @Override protected AttributeClassObserver newNominalClassObserver() { return LeafBlock.NOM; }
    @Override protected AttributeClassObserver newNumericClassObserver() { return LeafBlock.NUM; }

    /** MOA's HoeffdingTree.trainOnInstanceImpl verbatim, plus: the learning leaf is recorded; a leaf for an unseen branch is checked first. */
    @Override
    public void trainOnInstanceImpl(Instance inst) {
        if (NATT < 0) { NATT = inst.numAttributes() - 1; NCLS = inst.numClasses(); }
        LeafBlock.schema(inst); StatStore s = store(); s.requester = this; s.touch(key()); if (s.bounded) units();   // ablation A: the tree learning now is the requester
        if (this.treeRoot == null) {
            this.treeRoot = newLearningNode();
            this.activeLeafNodeCount = 1;
        }
        FoundNode foundNode = this.treeRoot.filterInstanceToLeaf(inst, null, -1);
        Node leafNode = foundNode.node;
        if (leafNode == null) {
            long grow = s.bounded ? StatStore.childListGrowth(foundNode.parent, foundNode.parentBranch) : 0;   // the parent's child list gets longer too
            if (s.bounded) { s.cause = 3; if (!s.fits(LEAF0 + grow) && !s.makeRoom(LEAF0 + grow, Double.POSITIVE_INFINITY)) { s.refusedLeaves++; return; } s.leavesUnseen++; }
            leafNode = newLearningNode();
            foundNode.parent.setChild(foundNode.parentBranch, leafNode);
            if (s.bounded) { StatStore.trimChildList(foundNode.parent); s.charge(key(), grow, "child_list"); s.childListCharged += grow; }
            this.activeLeafNodeCount++;
        }
        if (leafNode instanceof LearningNode) {
            LearningNode learningNode = (LearningNode) leafNode;
            this.current = learningNode;
            if (learningNode instanceof ActiveLearningNode) LeafBlock.begin(this, (LeafBlock) (Object) observers((ActiveLearningNode) learningNode), (ActiveLearningNode) learningNode, inst, this.classifierRandom);
            try { learningNode.learnFromInstance(inst, this); } finally { this.current = null; }
            if (this.growthAllowed
                    && (learningNode instanceof ActiveLearningNode)) {
                ActiveLearningNode activeLearningNode = (ActiveLearningNode) learningNode;
                double weightSeen = activeLearningNode.getWeightSeen();
                if (weightSeen
                        - activeLearningNode.getWeightSeenAtLastSplitEvaluation() >= this.gracePeriodOption.getValue()) {
                    { LeafBlock lb = (LeafBlock) (Object) observers(activeLearningNode); if (lb.woken && lb != LeafBlock.EMPTY_WOKEN) { long back = lb.endWoken(); if (bounded() && back != 0) { store().charge(key(), -back, "reservation_back"); store().resBack += back; } } }   // first split check after waking: protection and reservation end
                    attemptToSplit(activeLearningNode, foundNode.parent,
                            foundNode.parentBranch);
                    activeLearningNode.setWeightSeenAtLastSplitEvaluation(weightSeen);
                }
            }
        }
        if (this.trainingWeightSeenByModel
                % this.memoryEstimatePeriodOption.getValue() == 0) {
            estimateModelByteSizes();
        }
    }

    @Override
    public void resetLearningImpl() {
        StatStore s = StatStore.REGISTRY.get(this.storeIdOption.getValue());
        if (s != null && this.treeKey >= 0) { StatStore.TreeRec r = s.trees.get(this.treeKey); if (r != null && r.tree == this) s.treeDied(this.treeKey); }
        this.treeKey = -1;   // a copy (ARF background tree) shares the key until here and must not kill the owner's record
        super.resetLearningImpl();
    }

    @Override
    protected LearningNode newLearningNode(double[] initialClassObservations) {
        LearningNode n = withBlock(super.newLearningNode(initialClassObservations));
        if (bounded()) { if (LEAF0 < 0) LEAF0 = SizeOf.fullSizeOf(withBlock(super.newLearningNode(new double[Math.max(NCLS, initialClassObservations.length)]))) - SizeOf.fullSizeOf(LeafBlock.EMPTY); /* a count for every class */ StatStore st = store(); st.charge(key(), LEAF0, "new_leaf");
            st.activations++;
        }
        return n;
    }

    @Override
    protected void deactivateLearningNode(ActiveLearningNode node, SplitNode parent, int parentBranch) {
        long c = bounded() ? charged(node) : 0;
        if (bounded()) { LeafBlock lb = (LeafBlock) (Object) observers(node); if (lb.everWoken) { store().wokenRefrozen++; store().policies.levels.wokenThenFrozen(lb.woken); if (lb.woken) store().wokenRefrozenProtected++; if (lb == LeafBlock.EMPTY_WOKEN) store().wokenRefrozenNoRecord++; } }
        if (bounded()) { store().deactivations++; if (!attached(node, parent, parentBranch)) store().freezeNotAttached++; }
        release(node); super.deactivateLearningNode(node, parent, parentBranch);
        if (bounded()) store().charge(key(), INACTIVE - c, "deactivate");
        if (node == this.current) this.current = null;
    }

    @Override
    protected void activateLearningNode(InactiveLearningNode node, SplitNode parent, int parentBranch) {
        if (this.inMoaManager && node instanceof FrozenLeaf) return;
        if (this.inMoaManager && bounded() && LEAF0 >= 0 && !store().fits(LEAF0 - INACTIVE)) return;   // MOA's own reactivation is checked like any other allocation
        super.activateLearningNode(node, parent, parentBranch);
        if (bounded()) store().charge(key(), -(node instanceof FrozenLeaf ? ((FrozenLeaf) node).bytes() : INACTIVE), "activate");
    }

    /** MOA's own per-tree memory manager reactivates every inactive leaf while its per-tree limit is not reached: it still runs
     *  (it reactivates MOA's own pre-pruned leaves, as in stock MOA), but it skips leaves frozen by the forest-wide limit. */
    transient boolean inMoaManager = false;
    @Override
    public void enforceTrackerLimit() { this.inMoaManager = true; try { super.enforceTrackerLimit(); } finally { this.inMoaManager = false; } }

    boolean attached(Node node, SplitNode parent, int parentIndex) { return parent == null ? this.treeRoot == node : parent.getChild(parentIndex) == node; }

    @Override
    protected void attemptToSplit(ActiveLearningNode node, SplitNode parent, int parentIndex) {
        if (!attached(node, parent, parentIndex)) return;
        if (!node.observedClassDistributionIsPure()) {
            // A tree's first split check makes MOA build the table of its prepared helper objects (split criterion, estimators): the tree
            // object itself grows. That growth belongs to the fixed part and is counted here, once per tree object, by measuring the tree without its nodes.
            long frame0 = bounded() && !this.criterionCounted ? frameBytes() : -1;
            SplitCriterion splitCriterion = (SplitCriterion) getPreparedClassOption(this.splitCriterionOption);
            if (frame0 >= 0) { this.criterionCounted = true; store().fixedGrew(frameBytes() - frame0); }
            AttributeSplitSuggestion[] bestSplitSuggestions = node.getBestSplitSuggestions(splitCriterion, this);
            Arrays.sort(bestSplitSuggestions);
            boolean shouldSplit = false;
            if (bestSplitSuggestions.length < 2) {
                shouldSplit = bestSplitSuggestions.length > 0;
            } else {
                double hoeffdingBound = computeHoeffdingBound(splitCriterion.getRangeOfMerit(node.getObservedClassDistribution()),
                        this.splitConfidenceOption.getValue(), node.getWeightSeen());
                AttributeSplitSuggestion bestSuggestion = bestSplitSuggestions[bestSplitSuggestions.length - 1];
                AttributeSplitSuggestion secondBestSuggestion = bestSplitSuggestions[bestSplitSuggestions.length - 2];
                if ((bestSuggestion.merit - secondBestSuggestion.merit > hoeffdingBound)
                        || (hoeffdingBound < this.tieThresholdOption.getValue())) {
                    shouldSplit = true;
                }
                if ((this.removePoorAttsOption != null) && this.removePoorAttsOption.isSet()) {
                    Set<Integer> poorAtts = new HashSet<Integer>();
                    for (int i = 0; i < bestSplitSuggestions.length; i++) {
                        if (bestSplitSuggestions[i].splitTest != null) {
                            int[] splitAtts = bestSplitSuggestions[i].splitTest.getAttsTestDependsOn();
                            if (splitAtts.length == 1) {
                                if (bestSuggestion.merit - bestSplitSuggestions[i].merit > hoeffdingBound) {
                                    poorAtts.add(new Integer(splitAtts[0]));
                                }
                            }
                        }
                    }
                    for (int i = 0; i < bestSplitSuggestions.length; i++) {
                        if (bestSplitSuggestions[i].splitTest != null) {
                            int[] splitAtts = bestSplitSuggestions[i].splitTest.getAttsTestDependsOn();
                            if (splitAtts.length == 1) {
                                if (bestSuggestion.merit - bestSplitSuggestions[i].merit < hoeffdingBound) {
                                    poorAtts.remove(new Integer(splitAtts[0]));
                                }
                            }
                        }
                    }
                    for (int poorAtt : poorAtts) {
                        node.disableAttribute(poorAtt);
                    }
                }
            }
            if (shouldSplit) {
                AttributeSplitSuggestion splitDecision = bestSplitSuggestions[bestSplitSuggestions.length - 1];
                if (splitDecision.splitTest == null) {
                    // preprune - null wins
                    deactivateLearningNode(node, parent, parentIndex);
                } else {
                    SplitNode newSplit = newSplitNode(splitDecision.splitTest,
                            node.getObservedClassDistribution(), splitDecision.numSplits());
                    // ---- the gate: build the split only if its cost fits the forest's budget ----
                    long splitBytes = 0, old = 0;
                    if (bounded()) { StatStore s = store();
                        splitBytes = SizeOf.fullSizeOf(newSplit); old = charged(node); double need = splitBytes + (double) splitDecision.numSplits() * LEAF0 - old;
                        s.cause = 0; if (!s.fits(need) && !s.makeRoom(need, node.calculatePromise())) { s.refusedSplits++; return; }
                        if (!attached(node, parent, parentIndex)) return; }
                    if (bounded() && ((LeafBlock) (Object) observers(node)).everWoken) { store().wokenSplit++; store().policies.levels.wokenThenSplit(); }
                    release(node);
                    if (bounded()) { store().charge(key(), splitBytes - old, "split_node"); store().splitsDone++; store().leavesBySplit += splitDecision.numSplits(); }
                    for (int i = 0; i < splitDecision.numSplits(); i++) {
                        Node newChild = newLearningNode(splitDecision.resultingClassDistributionFromSplit(i));
                        newSplit.setChild(i, newChild);
                    }
                    this.activeLeafNodeCount--;
                    this.decisionNodeCount++;
                    this.activeLeafNodeCount += splitDecision.numSplits();
                    if (parent == null) {
                        this.treeRoot = newSplit;
                    } else {
                        parent.setChild(parentIndex, newSplit);
                    }
                }
                // manage memory
                enforceTrackerLimit();
            }
        }
    }

    static final java.lang.reflect.Field INIT;
    static { try { INIT = HoeffdingTree.ActiveLearningNode.class.getDeclaredField("isInitialized"); INIT.setAccessible(true); } catch (Exception e) { throw new RuntimeException(e); } }
    /** The leaf's list of observers becomes its block; isInitialized keeps MOA from replacing it at the first record. */
    static void setBlock(ActiveLearningNode n, LeafBlock b) { try { OBS.set(n, b); } catch (IllegalAccessException e) { throw new RuntimeException(e); } }
    static LearningNode withBlock(LearningNode n) { if (n instanceof ActiveLearningNode) try { OBS.set(n, LeafBlock.EMPTY); INIT.setBoolean(n, true); } catch (IllegalAccessException e) { throw new RuntimeException(e); } return n; }
    @Override public void statsGrow(long d) {
        if (!bounded() || this.current == null) return; StatStore s = store();
        if (!s.fits(d)) { s.cause = 1; s.makeRoom(d, Double.POSITIVE_INFINITY); }
        if (this.current != null) s.charge(key(), d, "leaf_block");   // null: the leaf itself was frozen, its block is detached
    }

    // ---- BoundedTree ----
    @Override public Object root() { return this.treeRoot; }
    @Override public long freedByFreezing(Object n) { return charged((ActiveLearningNode) n) - FrozenLeaf.bytes(((ActiveLearningNode) n).getObservedClassDistribution().length); }
    @Override public int attrsPerLeaf() { return -1; }
    @Override public void sharedGrew(long d) { if (bounded()) store().marginGrew(d); }
    @Override public void frozenGrew(long d) { if (bounded()) store().charge(key(), d, "frozen_leaf_class"); }
    @Override public FoundNode[] learningNodes() { return findLearningNodes(); }
    @Override public long freeze(FoundNode f) { long e = entries((ActiveLearningNode) f.node); deactivateLearningNode((ActiveLearningNode) f.node, f.parent, f.parentBranch);
        Node in = f.parent == null ? this.treeRoot : f.parent.getChild(f.parentBranch);
        if (in instanceof InactiveLearningNode && !(in instanceof FrozenLeaf)) { FrozenLeaf z = new FrozenLeaf(((InactiveLearningNode) in).getObservedClassDistribution());
            if (f.parent == null) this.treeRoot = z; else f.parent.setChild(f.parentBranch, z);
            if (bounded()) store().charge(key(), z.bytes() - INACTIVE, "frozen_leaf_size"); }   // deactivation charged the largest size; a frozen leaf is charged what it is
        return e; }
    @Override public Object wake(FoundNode f) { activateLearningNode((InactiveLearningNode) f.node, f.parent, f.parentBranch); return f.parent == null ? this.treeRoot : f.parent.getChild(f.parentBranch); }
    @Override public Object detachRoot() { Node r = this.treeRoot; this.treeRoot = null; return r; }
    @Override public void reattachRoot(Object root) { this.treeRoot = (Node) root; }
    @Override public void releaseAll() { if (this.treeRoot != null) for (FoundNode f : findLearningNodes()) if (f.node instanceof ActiveLearningNode) release((ActiveLearningNode) f.node); }

    static final java.lang.reflect.Field OBS;
    static { try { OBS = HoeffdingTree.ActiveLearningNode.class.getDeclaredField("attributeObservers"); OBS.setAccessible(true); } catch (Exception e) { throw new RuntimeException(e); } }

    @SuppressWarnings("unchecked")
    public static AutoExpandVector<AttributeClassObserver> observers(ActiveLearningNode node) {
        try { return (AutoExpandVector<AttributeClassObserver>) OBS.get(node); } catch (IllegalAccessException e) { throw new RuntimeException(e); }
    }

    static long entries(ActiveLearningNode node) { AutoExpandVector<AttributeClassObserver> v = observers(node); long e = 0; if (v != null) for (AttributeClassObserver o : v) {
        if (o instanceof StoredNumericObserver) e += ((StoredNumericObserver) o).entries; else if (o instanceof StoredNominalObserver) e += ((StoredNominalObserver) o).entries; } return e; }

    void release(ActiveLearningNode node) {
        AutoExpandVector<AttributeClassObserver> v = observers(node); if (v == null) return; StatStore s = store();
        for (AttributeClassObserver o : v) {
            if (o instanceof StoredNumericObserver) { StoredNumericObserver x = (StoredNumericObserver) o; x.dead = true; x.charged = false; if (x.id > 0) s.observerDied(x.id); }
            else if (o instanceof StoredNominalObserver) { StoredNominalObserver x = (StoredNominalObserver) o; x.dead = true; x.charged = false; if (x.id > 0) s.observerDied(x.id); } }
    }
}
