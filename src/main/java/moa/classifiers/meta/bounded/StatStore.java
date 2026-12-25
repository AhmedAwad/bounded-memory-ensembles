package moa.classifiers.meta.bounded;

import java.util.*;
import java.util.concurrent.atomic.AtomicLong;

/**
 * Shared store for the statistics of MOA's own attribute observers (StoredNumericObserver, StoredNominalObserver):
 * one exact table (open addressing, 16 B per slot, load at most 3/4) for all trees of an ensemble, grown up to the
 * largest power-of-two capacity within the budget. Statistics of observers whose leaf has split or been deactivated,
 * or whose tree has been dropped, are deleted when room is needed. Values are the same doubles MOA keeps, so the
 * learners behave exactly as stock MOA while the statistics fit.
 * Unbounded mode: beyond the budget, entries spill into a plain map (counted in bytes(), so the overflow is visible).
 * Bounded mode (budget for the whole model): an exact LEDGER of committed bytes (store capacity + tree nodes x unit sizes
 * + tree objects) is checked BEFORE every commitment: a split (BoundedTree gate), a new statistics entry, a table growth
 * (old + new arrays counted while both exist). If it does not fit, room is made by freezing the least promising active
 * leaves of the whole forest (MOA's promise and deactivation), only leaves less promising than the requester; their
 * statistics are deleted in place. If still no room, the commitment is refused. Frozen leaves are woken (most promising
 * first) when memory is released (a tree dies).
 * Key: marker bit, observer id (39 bits), slot (24 bits).
 */
public final class StatStore {
    static final Map<Integer, StatStore> REGISTRY = new HashMap<>();
    static final AtomicLong OBS_IDS = new AtomicLong();
    public static void register(int id, StatStore s) { REGISTRY.put(id, s); }
    static StatStore get(int id) { StatStore s = REGISTRY.get(id); if (s == null) throw new IllegalStateException("no StatStore " + id); return s; }

    public final long budget; final int maxCap; public final boolean bounded;
    // diagnostics: freezes and room requests by cause
    public static final String[] CAUSES = {"split", "observer", "new_tree", "unseen_branch_leaf", "table_full"};
    public int cause = 0; public final long[] frozenBy = new long[5], roomCalls = new long[5];
    public long activations = 0, deactivations = 0, freezeNotAttached = 0;
    public long splitsDone = 0, leavesBySplit = 0, leavesUnseen = 0, observersCharged = 0, treesRegistered = 0;
    long refusedLeaves = 0, refusedSplits = 0, frozen = 0, woken = 0, droppedEntries = 0, shrinks = 0, makeRooms = 0; long maxCommitted = 0;
    long[] keys; double[] vals; int cap, log, size;
    final Map<Long, Double> spill = new HashMap<>();
    final Set<Long> dead = new HashSet<>();
    long rebuilds = 0, spillWrites = 0, deletedObservers = 0; int maxSize = 0;

    static final class TreeRec { final List<Long> obs = new ArrayList<>(); long lastTouch; final boolean mortal; final long timeout;
        BoundedTree tree; long bytes;   // bounded mode: owner, committed node bytes
        TreeRec(boolean m, long t, long now) { this.mortal = m; this.timeout = t; this.lastTouch = now; } }
    final Map<Integer, TreeRec> trees = new HashMap<>(); int nextTree = 0; long now = 0; int deadTrees = 0;

    public StatStore(long budgetBytes) { this(budgetBytes, false); }
    public StatStore(long budgetBytes, boolean bounded) { this(budgetBytes, bounded, Policies.named(System.getProperty("bme.policies"))); }
    /** The base with the policies it is to use: one per slot. */
    public StatStore(long budgetBytes, boolean bounded, Policies policies) { this.policies = policies; this.budget = budgetBytes; this.bounded = bounded; this.maxCap = (int) Math.min(1 << 30, Math.max(1024, Long.highestOneBit(budgetBytes / 16))); alloc(0); }
    public final Policies policies;
    // ---- what policies may see: read-only views; the base alone charges, freezes and wakes ----
    final LeafView leafView = new LeafView();
    final class Forest implements ForestView {
        BoundedTree tree; long full = -1;
        @Override public long budget() { return StatStore.this.budget; }
        @Override public long committed() { return StatStore.this.committed(); }
        @Override public double emptyLeaf() { return this.tree.wakeCost(new double[]{0, 1}); }
        @Override public double leafWith(double statisticsBytes) { return this.tree.wakeCost(new double[]{statisticsBytes, 1}); }
        @Override public double firstLeaf() { return this.tree.wakeCost(new double[]{0, 0}); }
        @Override public double highestFrozenSinceLastWake() { return StatStore.this.frozenLevel; }
        @Override public long fixedPart() { return fixedNow(); }
        @Override public long highestFixedPart() { return Math.max(fixedPeak, fixedNow()); }
        @Override public long fullBlock() { if (this.full < 0) this.full = LeafBlock.reserveFor(this.tree.attrsPerLeaf()); return this.full; }
    }
    final Forest forest = new Forest();
    long fixedPeak = 0; boolean treeDropped = false; public long wakeRoundsSkipped = 0;
    long fixedNow() { return this.shell + this.pendingShell + this.shellReserve; }
    double frozenLevel = -1;   // a fact for policies: highest usefulness frozen since the last round of waking
    public long wakeNotAdmitted = 0, protSpared = 0; public final long[] protFrozenBy = new long[5];
    double rank(Walk w, moa.classifiers.trees.HoeffdingTree.Node n) { return this.policies.freezeRank.rank(this.leafView.at(n, w.tree, w.rec.timeout)); }   // PROTOTYPE: no table, the statistics live in the leaves

    void alloc(int c) { this.cap = c; this.log = Integer.numberOfTrailingZeros(c); this.keys = new long[c]; this.vals = new double[c]; this.size = 0; }
    int home(long k) { return (int) (mix(k) >>> (64 - this.log)); }
    /** SplitMix64 finaliser (same function the runs used). */
    static long mix(long z) { z = (z ^ (z >>> 30)) * 0xBF58476D1CE4E5B9L; z = (z ^ (z >>> 27)) * 0x94D049BB133111EBL; return z ^ (z >>> 31); }
    static long key(long obs, int slot) { return (1L << 63) | ((obs & 0x7FFFFFFFFFL) << 24) | (slot & 0xFFFFFF); }
    static long obsOf(long k) { return (k >>> 24) & 0x7FFFFFFFFFL; }
    static long newObserverId() { return OBS_IDS.incrementAndGet(); }

    // ---- THE BASE'S OWN MEMORY (this object, its record per tree, the arrays that describe the stream) is part of what must fit in the budget.
    // bytes() measures it; the size check of a run adds it to the learner's size. The count holds it too: exact at every audit, and in between
    // one measured record per tree that is added or removed.
    public long bytes() { return ownMemory(); }
    long ownAtLastAudit = 0, recsAtAudit = 0, recUnit = -1; public long lostCharges = 0;
    long ownMemory() {
        Object m = this.model; BoundedTree rq = this.requester, ft = this.forest.tree; this.leafView.clear(); this.held.clear(); /* the list of held trees points into the model; it is rebuilt at the next reading of the learner */ BoundedTree[] ts = new BoundedTree[this.trees.size()]; int i = 0;
        for (TreeRec r : this.trees.values()) { ts[i++] = r.tree; r.tree = null; } this.model = null; this.requester = null; this.forest.tree = null;
        try { long b = moa.core.SizeOf.fullSizeOf(this);
            if (LeafBlock.NOMINAL != null) b += moa.core.SizeOf.sizeOf(LeafBlock.NOMINAL) + moa.core.SizeOf.sizeOf(LeafBlock.CARD);
            if (!LeafBlock.sharedCounted && LeafBlock.ALL != null) b += moa.core.SizeOf.sizeOf(LeafBlock.ALL) + (LeafBlock.ALLOFF == null ? 0 : moa.core.SizeOf.sizeOf(LeafBlock.ALLOFF));   // no leaf uses them (ARF): they are the base's
            return b;
        } finally { this.model = m; this.requester = rq; this.forest.tree = ft; i = 0; for (TreeRec r : this.trees.values()) r.tree = ts[i++]; }
    }
    long recUnit() { if (this.recUnit < 0) { java.util.TreeMap<Integer, TreeRec> a = new java.util.TreeMap<>(); a.put(1000, new TreeRec(false, 0, 0)); long one = moa.core.SizeOf.fullSizeOf(a); a.put(2000, new TreeRec(false, 0, 0)); this.recUnit = moa.core.SizeOf.fullSizeOf(a) - one; } return this.recUnit; }
    /** What the count holds for the base's own memory. */
    long ownCountedNow() { return this.bounded ? this.ownAtLastAudit + recUnit() * (this.trees.size() - this.recsAtAudit) : 0; }

    double get(long k) {
        for (int i = home(k); ; i = (i + 1) & (this.cap - 1)) { long q = this.keys[i]; if (q == 0) break; if (q == k) return this.vals[i]; }
        if (this.spill.isEmpty()) return Double.NaN; Double v = this.spill.get(k); return v == null ? Double.NaN : v;
    }

    /** Returns 1 if a new entry was created, 0 if updated, -1 if refused (bounded mode, no room even after freezing). */
    int put(long k, double v) {
        int i = home(k); for (; ; i = (i + 1) & (this.cap - 1)) { long q = this.keys[i]; if (q == 0) break; if (q == k) { this.vals[i] = v; return 0; } }
        if (!this.spill.isEmpty() && this.spill.containsKey(k)) { this.spill.put(k, v); return 0; }
        if (this.bounded) {
            if (!hasRoom() && !this.dead.isEmpty()) deleteDead();
            while (!hasRoom() && this.cap < this.maxCap && committed() + 32L * this.cap <= this.budget) rebuild(this.cap * 2);   // old + new arrays while copying: the full ledger
            if (!hasRoom()) { int c0 = this.cause; this.cause = 4; entryRoom(); this.cause = c0; }
            if (!hasRoom()) { this.droppedEntries++; return -1; }
            insert(k, v); this.maxSize = Math.max(this.maxSize, this.size); this.site = "table_entry"; noteCommitted(); this.site = "other"; return 1;
        }
        if (!hasRoom() && !this.dead.isEmpty()) { rebuild(this.cap); this.dead.clear(); this.rebuilds++; }
        while (!hasRoom() && this.cap < this.maxCap) rebuild(this.cap * 2);
        if (!hasRoom()) { this.spill.put(k, v); this.spillWrites++; return 1; }
        insert(k, v); this.maxSize = Math.max(this.maxSize, this.size); return 1;
    }

    // ---------------- bounded mode: ledger ----------------
    long nodeBytes() { long b = 0; for (TreeRec r : this.trees.values()) b += r.bytes; return b; }
    long others() { return nodeBytes() + this.shell + this.pendingShell + this.shellReserve + ownCountedNow(); }
    public long committed() { return 16L * this.cap + others(); }

    // ---- hysteresis (standard anti-thrashing; fixed fractions of the budget, no stream-specific values) ----
    // wake frozen leaves only when committed <= LOW of the budget, and only up to HIGH; a woken leaf is not frozen again for one
    // grace period of its tree unless nothing else can be frozen; wakes run at most once per instance, after a release.
    // the two levels come from the Levels policy
    // ---- ablations (-Dbme.freeze=forest|tree|none; default forest = the method) ----
    // tree (A): FREEZING only within the requesting tree (the tree learning now); waking unchanged (forest-wide, by promise); commitments with no requesting tree
    //           (shell growth measured in tick) fall back to the whole forest and are counted in noRequester.
    // none (C): no freezing and no waking; a commitment that does not fit after deleting dead entries is refused (postponed).
    public static final String FREEZE = System.getProperty("bme.freeze", "forest");
    static final boolean TREE_SCOPE = FREEZE.equals("tree"), NO_FREEZE = FREEZE.equals("none");
    static { if (!TREE_SCOPE && !NO_FREEZE && !FREEZE.equals("forest")) throw new IllegalArgumentException("bme.freeze=" + FREEZE); }
    public BoundedTree requester; public long noRequester = 0; public long refusedCharged = 0;   // refused observers kept by MOA in live leaves, charged (leak fix)
    // a woken leaf carries a mark in its own block (LeafBlock.woken); no list of woken leaves is kept
    boolean wakeDue = false;
    /** Protected until the leaf itself has learned one grace period of weight since it was woken. */
    public long protChecks = 0, protYes = 0;

    // ---- the model outside the tree nodes (stream header, ensemble objects, drift detectors, tree objects): measured, never assumed ----
    Object model; public long shell = 0, pendingShell = 0, shellMeasures = 0; boolean shellDirty = true;
    public void attach(Object model) { this.model = model; this.shellDirty = true; }
    // ---- THE FIXED PART IS COUNTED FROM THE STATE OF THE ENSEMBLE; A FULL MEASUREMENT IS A RARE AUDIT ----
    // fixed part = last audited value (shell) + what has changed since (pendingShell):
    //     one member's own size x (members now - members at the audit) + one row's size x (detector rows now - rows at the audit).
    // Members and rows are read from the ensemble itself, once per record and whenever a tree is first used, so a member that is
    // created or dropped is counted at once and never twice. Nothing is guessed: both unit sizes are measured on real objects.
    // The audit (every 1,000 records, and at 1, 2, 4, ... early on) measures the model with every tree's nodes detached,
    // replaces the count and RECORDS how far the count had drifted. During the first record the model is still being built
    // by the learner, so it is measured at every new member.
    public long audits = 0, driftOverMax = 0, driftUnderMax = 0, driftAbsSum = 0; long unit = -1, membersAtAudit = 0, rowsAtAudit = 0;
    static final boolean AUDITLOG = Boolean.getBoolean("bme.auditlog");
    /** The audit. */
    void measureShell() {
        if (this.model == null) return; List<BoundedTree> T = new ArrayList<>(); List<Object> R = new ArrayList<>();
        long[] c = census(); if (c != null && this.shellMeasures > 0 && this.unit >= 0) this.pendingShell = changed(c);   // the count as it stands at this moment
        for (TreeRec r : this.trees.values()) if (r.tree != null) { T.add(r.tree); R.add(r.tree.detachRoot()); }
        long counted = this.shell + this.pendingShell, measured;
        try { measured = moa.core.SizeOf.fullSizeOf(this.model); } finally { for (int i = 0; i < T.size(); i++) T.get(i).reattachRoot(R.get(i)); }
        if (this.shellMeasures > 0 && this.now > 1) {   // the drift of the count: a result, never silent
            long drift = counted - measured; this.audits++; this.driftAbsSum += Math.abs(drift);
            if (drift > this.driftOverMax) this.driftOverMax = drift; if (-drift > this.driftUnderMax) this.driftUnderMax = -drift;
            if (-drift > this.shellReserve) this.shellReserve = -drift;   // the one safety margin: the largest amount the count was ever below the measurement
            if (AUDITLOG) System.out.println("AUDIT,now=" + this.now + ",drift=" + drift + ",measured=" + measured + ",pending=" + this.pendingShell + (c == null ? "" : ",members=" + c[0] + ",rows=" + c[1]) + ",unit=" + this.unit);
        }
        this.ownAtLastAudit = ownMemory(); this.recsAtAudit = this.trees.size();
        this.shell = measured; this.pendingShell = 0; this.extraFixed = 0; if (c == null) this.ownAtAudit = ownState(); if (c != null) { this.membersAtAudit = c[0]; this.rowsAtAudit = c[1]; }
        this.shellDirty = false; this.shellMeasures++; this.site = "shell_measure"; noteCommitted(); this.site = "other";
        if (committed() > this.budget) { this.cause = 2; makeRoom(0, Double.POSITIVE_INFINITY); }   // growth outside the trees: make room at once
    }
    // ---- learners whose members never change (OOB, UOB): the learner's OWN small state (e.g. OOB's lists of majority and minority classes) can still
    // grow during a record. It is measured after every record (a few hundred bytes, no tree is touched) and the count follows it; the audit resets it.
    java.lang.reflect.Field[] ownFields; long ownAtAudit = 0; public long ownCounted = 0, marginShared = 0, marginOwn = 0;
    long ownState() {
        if (this.model == null || this.model instanceof BoundedTree) return 0;
        try {
            if (this.ownFields == null) { List<java.lang.reflect.Field> F = new ArrayList<>();
                for (Class<?> k = this.model.getClass(); k != null && k != moa.classifiers.AbstractClassifier.class && k != Object.class; k = k.getSuperclass()) for (java.lang.reflect.Field f : k.getDeclaredFields()) {
                    if (java.lang.reflect.Modifier.isStatic(f.getModifiers()) || f.getType().isPrimitive()) continue; Class<?> ty = f.getType();
                    if (moa.classifiers.Classifier.class.isAssignableFrom(ty) || (ty.isArray() && moa.classifiers.Classifier.class.isAssignableFrom(ty.getComponentType())) || com.github.javacliparser.Option.class.isAssignableFrom(ty)) continue;   // the trees and the options are not "own state"
                    f.setAccessible(true); F.add(f); }
                this.ownFields = F.toArray(new java.lang.reflect.Field[0]);
                // Java keeps one empty array (16 B) for all empty lists of the program. A list of the learner that gets its first element moves to an array of its own,
                // and its measured size then no longer contains those 16 B: its growth looks 16 B smaller than it is. Kept free once, per field.
                if (this.bounded) { this.shellReserve += 16L * this.ownFields.length; this.marginOwn += 16L * this.ownFields.length; } }
            long b = 0; for (java.lang.reflect.Field f : this.ownFields) { Object v = f.get(this.model); if (v != null) b += moa.core.SizeOf.fullSizeOf(v); } return b;
        } catch (Exception e) { throw new RuntimeException(e); }
    }
    long ownChanged() { return this.extraFixed + ownState() - this.ownAtAudit; }
    /** After every record (called by BoundedEnsemble): for learners without a member list, bring the fixed part up to date from the learner's own state. */
    long ownSign = -1, heldMost = 0;
    /** The base's own memory changes only when one of its own collections changes size; then it is measured again (a walk over a few kB). */
    void ownRefresh() {
        if (this.held.size() > this.heldMost) this.heldMost = this.held.size();
        for (int pass = 0; pass < 6; pass++) {   // recording the new count can itself add an entry to the base's notes: repeat until nothing has changed
            long s = this.trees.size() * 1000003L + this.dead.size() * 10007L + this.overBy.size() * 101L + this.spill.size() * 7L + this.heldMost * 1000000007L + (this.lastParts == null ? 0 : 1);
            if (s == this.ownSign) return; this.ownSign = s; long before = ownCountedNow(); this.ownAtLastAudit = ownMemory(); this.recsAtAudit = this.trees.size();
            if (ownCountedNow() != before) { this.site = "own_memory"; noteCommitted(); this.site = "other"; if (ownCountedNow() > before && committed() > this.budget) { this.cause = 2; makeRoom(0, Double.POSITIVE_INFINITY); } }
        }
    }
    public void afterRecord() {
        if (!this.bounded || this.model == null) return;
        try { afterRecordFixed(); } finally { ownRefresh(); }
    }
    void afterRecordFixed() {
        if (this.model instanceof BoundedTree) return;
        if (census() != null) { releaseDropped(); if (this.now <= 1) measureShell(); else countFixed(); return; }   // ARF: members created or dropped during this record, and the detectors' growth, are counted before the record ends
        long p = ownChanged(); if (p == this.pendingShell) return; boolean grew = p > this.pendingShell; this.ownCounted += p - this.pendingShell; this.pendingShell = p;
        this.site = "fixed_part"; noteCommitted(); this.site = "other"; if (grew && committed() > this.budget) { this.cause = 2; makeRoom(0, Double.POSITIVE_INFINITY); }
    }
    /** Arrays shared by all leaves that observe all attributes exist once per model: counted once, for good. */
    void marginGrew(long d) { if (!this.bounded || d <= 0) return; this.shellReserve += d; this.marginShared += d; this.site = "fixed_part"; noteCommitted(); this.site = "other"; if (committed() > this.budget) { this.cause = 2; makeRoom(0, Double.POSITIVE_INFINITY); } }
    long extraFixed = 0; public long criterionCharged = 0;   // growth of the fixed part since the audit that the members-and-rows count does not see
    long changed(long[] c) { return this.unit * (c[0] - this.membersAtAudit) + ROW * (c[1] - this.rowsAtAudit) + this.extraFixed; }
    /** The fixed part grew by d bytes at a known event (a tree's first split check creates its split criterion inside the tree's options). */
    void fixedGrew(long d) {
        if (d <= 0) return; this.extraFixed += d; this.criterionCharged += d; long[] c = census();
        if (c == null) this.pendingShell = ownChanged(); else if (this.unit < 0) this.pendingShell += d; else this.pendingShell = changed(c);
        this.site = "fixed_part"; noteCommitted(); this.site = "other";
        if (committed() > this.budget) { this.cause = 2; makeRoom(0, Double.POSITIVE_INFINITY); }
    }
    /** Brings the count of the fixed part up to date from the ensemble's state. Cheap: one pass over the members, no measuring. */
    void countFixed() {
        long[] c = census(); if (c == null) return;
        if (unit() < 0) { if (c[0] != this.membersAtAudit) measureShell(); return; }   // no member's size known yet: measure
        long p = changed(c); if (p == this.pendingShell) return;
        boolean grew = p > this.pendingShell; this.pendingShell = p; this.site = "fixed_part"; noteCommitted(); this.site = "other";
        if (grew && committed() > this.budget) { this.cause = 2; makeRoom(0, Double.POSITIVE_INFINITY); }
    }
    /** A tree is used for the first time: a member may have been created. */
    void memberAdded() { if (this.now <= 1 || census() == null) { this.cause = 2; measureShell(); } else countFixed(); }
    /** One member's own size, measured once on a real member: the size of two members together minus the size of one, so that
     *  whatever members share is not counted. For ARF the member's evaluator and its two detectors (without their rows) belong to it. */
    long unit() {
        if (this.unit >= 0 || this.now <= 1) return this.unit;
        BoundedTree a = null, b = null; for (TreeRec r : this.trees.values()) if (r.tree != null) { if (b == null) b = r.tree; else { a = r.tree; break; } }   // b: the oldest member, a: the reference
        if (a == null) return -1;
        Object ra = a.detachRoot(), rb = b.detachRoot();
        try {
            Object[] pa = parts(a), pb = parts(b); Object[] both = new Object[pa.length + pb.length]; System.arraycopy(pa, 0, both, 0, pa.length); System.arraycopy(pb, 0, both, pa.length, pb.length);
            long own = (moa.core.SizeOf.fullSizeOf(both) - moa.core.SizeOf.fullSizeOf(new Object[both.length])) - (moa.core.SizeOf.fullSizeOf(pa) - moa.core.SizeOf.fullSizeOf(new Object[pa.length]));
            this.unit = own + detectorBase(b);
            // A member that the learner creates during a record is counted at the next record. One member's size is kept free for that moment.
            if (this.unit > this.shellReserve) this.shellReserve = this.unit;
        } catch (Exception e) { throw new RuntimeException(e); } finally { a.reattachRoot(ra); b.reattachRoot(rb); }
        return this.unit;
    }
    static java.lang.reflect.Field fCls, fEval;
    /** The ensemble's own record of a tree (ARF), or null. */
    Object memberOf(BoundedTree t) throws Exception {
        if (!(this.model instanceof moa.classifiers.meta.AdaptiveRandomForest)) return null; initDetectorFields();
        Object[] E = (Object[]) fEns.get(this.model); if (E == null) return null;
        for (Object l : E) for (Object x = l; x != null; x = fBkg.get(x)) if (fCls.get(x) == t) return x;
        return null;
    }
    Object[] parts(BoundedTree t) throws Exception { Object m = memberOf(t); return m == null ? new Object[]{t} : new Object[]{t, fEval.get(m)}; }
    /** A member's two detectors without their rows. */
    long detectorBase(BoundedTree t) throws Exception {
        Object m = memberOf(t); if (m == null) return 0; long b = 0;
        for (java.lang.reflect.Field f : new java.lang.reflect.Field[]{fDrift, fWarn}) { Object d = f.get(m); if (d == null) continue; b += moa.core.SizeOf.fullSizeOf(d);
            if (DETECTORS && d instanceof moa.classifiers.core.driftdetection.ADWINChangeDetector) { Object w = fAdwin.get(d); if (w != null) b -= (fRow.getInt(w) + 1) * ROW; } }
        return Math.max(0, b);
    }

    // ---- detector windows (shell fix 2026-12-15): ARF's ADWIN drift/warning detectors grow between shell measurements
    // (one bucket row at a time, fastest early). Their growth is charged as it happens: rows counted every instance,
    // each new row charged at its measured size; shrinking is credited only at the next measurement (conservative).
    static final boolean DETECTORS = !Boolean.getBoolean("bme.noDetectorCharge");
    static java.lang.reflect.Field fEns, fDrift, fWarn, fBkg, fAdwin, fRow; static long ROW = -1;
    static void initDetectorFields() throws Exception {
        if (fEns != null) return;
        fEns = moa.classifiers.meta.AdaptiveRandomForest.class.getDeclaredField("ensemble");
        Class<?> bl = Class.forName("moa.classifiers.meta.AdaptiveRandomForest$ARFBaseLearner");
        fDrift = bl.getDeclaredField("driftDetectionMethod"); fWarn = bl.getDeclaredField("warningDetectionMethod"); fBkg = bl.getDeclaredField("bkgLearner");
        fAdwin = moa.classifiers.core.driftdetection.ADWINChangeDetector.class.getDeclaredField("adwin");
        fRow = moa.classifiers.core.driftdetection.ADWIN.class.getDeclaredField("lastBucketRow");
        fCls = bl.getField("classifier"); fEval = bl.getField("evaluator");
        for (java.lang.reflect.Field f : new java.lang.reflect.Field[]{fEns, fDrift, fWarn, fBkg, fAdwin, fRow}) f.setAccessible(true);
        // bytes of one bucket row, measured: largest size increase per added row while feeding a fresh ADWIN
        moa.classifiers.core.driftdetection.ADWIN w = new moa.classifiers.core.driftdetection.ADWIN(); long s0 = moa.core.SizeOf.fullSizeOf(w); int r0 = fRow.getInt(w); long best = 0;
        java.util.Random rnd = new java.util.Random(1);
        for (int i = 0; i < 200000; i++) { w.setInput(rnd.nextInt(2)); int r = fRow.getInt(w); if (r > r0) { long s = moa.core.SizeOf.fullSizeOf(w); best = Math.max(best, (s - s0) / (r - r0)); s0 = s; r0 = r; } }
        ROW = best;
    }
    /** {members, detector rows} of an ARF model, background members included; null for other learners (their members never change). */
    final java.util.IdentityHashMap<Object, Boolean> held = new java.util.IdentityHashMap<>(); public long droppedAtOnce = 0;
    /** ARF: a tree that has a record but that the learner no longer holds was dropped: its record goes now (not after a waiting time). Call right after census(). */
    void releaseDropped() {
        boolean any = false; for (Iterator<TreeRec> it = this.trees.values().iterator(); it.hasNext(); ) { TreeRec r = it.next(); if (r.tree != null && !this.held.containsKey(r.tree)) { kill(r); it.remove(); any = true; this.droppedAtOnce++; } }
        if (any) { this.shellDirty = false; if (this.bounded) { deleteDead(); this.wakeDue = true; this.treeDropped = true; } }
    }
    long[] census() {
        if (!(this.model instanceof moa.classifiers.meta.AdaptiveRandomForest)) return null;
        try { initDetectorFields(); Object[] E = (Object[]) fEns.get(this.model); if (E == null) return new long[]{0, 0}; long rows = 0, mem = 0;
            this.held.clear();
            for (Object l : E) for (Object x = l; x != null; x = fBkg.get(x)) { mem++; this.held.put(fCls.get(x), Boolean.TRUE); if (DETECTORS) for (java.lang.reflect.Field f : new java.lang.reflect.Field[]{fDrift, fWarn}) {
                Object d = f.get(x); if (d instanceof moa.classifiers.core.driftdetection.ADWINChangeDetector) { Object a = fAdwin.get(d); if (a != null) rows += fRow.getInt(a) + 1; } } }
            return new long[]{mem, rows}; } catch (Exception e) { throw new RuntimeException(e); }
    }
    /** Diagnostic (gap analysis): true size of the model outside the tree nodes now, no state changed. */
    public long trueShellNow() { if (this.model == null) return -1; List<BoundedTree> T = new ArrayList<>(); List<Object> R = new ArrayList<>();
        for (TreeRec r : this.trees.values()) if (r.tree != null) { T.add(r.tree); R.add(r.tree.detachRoot()); }
        try { return moa.core.SizeOf.fullSizeOf(this.model); } finally { for (int i = 0; i < T.size(); i++) T.get(i).reattachRoot(R.get(i)); } }
    public long ledgerShell() { return this.shell + this.pendingShell + this.shellReserve; }
    public long ledgerNodes() { return nodeBytes(); }
    public long shellReserve = 0;   // the safety margin of the fixed part (see the audit)
    // ---- a split node's child list: a branch for a value not seen before the split makes it longer. MOA's list would grow by half each
    // time; it is cut to its exact length (same content, so the learner is unchanged) and the added slots are charged. ----
    public long childListCharged = 0;
    static final java.lang.reflect.Field CHILDREN; static long REF = -1;   // bytes of one reference, measured
    static { try { CHILDREN = moa.classifiers.trees.HoeffdingTree.SplitNode.class.getDeclaredField("children"); CHILDREN.setAccessible(true); } catch (Exception e) { throw new RuntimeException(e); } }
    static ArrayList<?> childList(moa.classifiers.trees.HoeffdingTree.SplitNode p) { try { return (ArrayList<?>) CHILDREN.get(p); } catch (IllegalAccessException e) { throw new RuntimeException(e); } }
    static long listBytes(int slots) { if (REF < 0) REF = Math.round((moa.core.SizeOf.fullSizeOf(new Object[1024]) - 16) / 1024.0); return (16 + REF * slots + 7) / 8 * 8; }
    static long childListGrowth(moa.classifiers.trees.HoeffdingTree.SplitNode p, int branch) { int n = childList(p).size(); return branch < n ? 0 : listBytes(branch + 1) - listBytes(n); }
    static void trimChildList(moa.classifiers.trees.HoeffdingTree.SplitNode p) { childList(p).trimToSize(); }
    boolean fits(double need) { return committed() + need <= this.budget; }
    public String site = "other"; public final java.util.TreeMap<String, long[]> overBy = new java.util.TreeMap<>();   // diagnostics: which charge took the ledger over the budget
    long[] lastParts = null; int dbgPrinted = 0;
    long[] parts() { return new long[]{16L * this.cap, nodeBytes(), this.shell, this.pendingShell, this.shellReserve, 0}; }
    void noteCommitted() { long[] p = parts(); long c0 = 0; for (long x : p) c0 += x;
        if (this.bounded && c0 > this.budget && this.lastParts != null && this.dbgPrinted < 8) { long l = 0; for (long x : this.lastParts) l += x;
            if (l <= this.budget) { this.dbgPrinted++; System.err.println("DBG over at " + this.site + " now=" + java.util.Arrays.toString(p) + " last=" + java.util.Arrays.toString(this.lastParts)); } }
        this.lastParts = p;
        long c = committed(); if (c > this.maxCommitted) this.maxCommitted = c;
        if (this.bounded && c > this.budget) { long[] o = this.overBy.computeIfAbsent(this.site, k -> new long[2]); o[0]++; o[1] = Math.max(o[1], c - this.budget); } }
    void charge(int tree, double delta) { TreeRec r = this.trees.get(tree); if (r != null) { r.bytes += Math.round(delta); noteCommitted(); } else if (delta > 0) this.lostCharges++; }   // a charge for a tree without a record cannot be counted: must stay 0, printed with every run
    void charge(int tree, double delta, String site) { this.site = site; charge(tree, delta); this.site = "other"; }
    public String overLine() { StringBuilder b = new StringBuilder("OVER"); for (java.util.Map.Entry<String, long[]> e : this.overBy.entrySet()) b.append(',').append(e.getKey()).append("=").append(e.getValue()[0]).append("x_max").append(e.getValue()[1]); return b.toString(); }

    /** Deletes dead observers' entries in place (backward-shift deletion: no second array). */
    void deleteDead() {
        if (this.dead.isEmpty()) return; boolean any = true;
        while (any) { any = false; for (int i = 0; i < this.cap; i++) while (this.keys[i] != 0 && this.dead.contains(obsOf(this.keys[i]))) { removeAt(i); any = true; } }
        this.dead.clear(); this.rebuilds++;
    }
    void removeAt(int i) {
        int j = i, m = this.cap - 1;
        while (true) { j = (j + 1) & m; long q = this.keys[j]; if (q == 0) break; int h = home(q);
            boolean stay = i <= j ? (i < h && h <= j) : (i < h || h <= j);
            if (!stay) { this.keys[i] = q; this.vals[i] = this.vals[j]; i = j; } }
        this.keys[i] = 0; this.vals[i] = 0; this.size--;
    }
    /** Halves the table while it is at most a quarter full and the transient (old + new arrays) fits. */
    void shrink() {
        while (this.cap > 1024 && this.size <= this.cap / 8 && committed() + 8L * this.cap <= this.budget) { rebuild(this.cap / 2); this.shrinks++; }
    }

    /** Active leaves of all live trees, least promising first, below a promise limit. */
    List<Object[]> activeLeaves(double maxPromise) {
        List<Object[]> L = new ArrayList<>(); java.util.IdentityHashMap<Object, double[]> keep = new java.util.IdentityHashMap<>();
        BoundedTree only = TREE_SCOPE ? this.requester : null; if (TREE_SCOPE && only == null) this.noRequester++;
        for (TreeRec r : new ArrayList<>(this.trees.values())) if (r.tree != null && (only == null || r.tree == only))
            for (moa.classifiers.trees.HoeffdingTree.FoundNode f : r.tree.learningNodes())
                if (f.node instanceof moa.classifiers.trees.HoeffdingTree.ActiveLearningNode) { double p = f.node.calculatePromise(); boolean pr = marked(f.node, r.timeout); if (p < maxPromise) L.add(new Object[]{r.tree, f, p, pr}); }
        L.sort((a, b) -> { int c = Boolean.compare((Boolean) a[3], (Boolean) b[3]); return c != 0 ? c : Double.compare((Double) a[2], (Double) b[2]); });   // unprotected first
        return L;
    }

    // ---- choosing leaves without sorting them: a walk adds up bytes per range of promise, the cut-off follows, a second walk acts.
    // Memory: two small tables, whatever the number of leaves. -Dbme.sorted=true restores the sorted list (for comparison).
    static final boolean SORTED = Boolean.getBoolean("bme.sorted");
    public long rankings = 0, refinements = 0, wakeRankings = 0; int firstTree = 0;
    static final int ROWS = 66, PARTS = 64;
    /** Range of a promise: 0 for none, then one range per power of two, from 2^-20 up to 2^44. */
    static int row(double p) { return p <= 0 ? 0 : Math.max(1, Math.min(ROWS - 1, Math.getExponent(p) + 21)); }
    static double low(int row) { return row == 0 ? 0 : Math.scalb(1.0, row - 21); }
    /** Visits every leaf of every tree in place: no list of leaves is built. */
    abstract class Walk {
        boolean stop = false; BoundedTree tree; TreeRec rec; moa.classifiers.trees.HoeffdingTree.SplitNode parent; int branch;
        abstract void leaf(moa.classifiers.trees.HoeffdingTree.Node n);
        void visit(moa.classifiers.trees.HoeffdingTree.Node n, moa.classifiers.trees.HoeffdingTree.SplitNode p, int b) {
            if (this.stop || n == null) return;
            if (n instanceof moa.classifiers.trees.HoeffdingTree.SplitNode) { moa.classifiers.trees.HoeffdingTree.SplitNode s = (moa.classifiers.trees.HoeffdingTree.SplitNode) n; ArrayList<?> c = childList(s); for (int i = 0; i < c.size() && !this.stop; i++) visit((moa.classifiers.trees.HoeffdingTree.Node) c.get(i), s, i); }
            else { this.parent = p; this.branch = b; leaf(n); }
        }
        /** Trees are visited from a different first tree each time, so that no tree is always served first. */
        void all(int first) { TreeRec[] T = trees.values().toArray(new TreeRec[0]); for (int i = 0; i < T.length && !this.stop; i++) { this.rec = T[(i + first) % T.length]; this.tree = this.rec.tree; if (this.tree != null) visit((moa.classifiers.trees.HoeffdingTree.Node) this.tree.root(), null, -1); } }
        moa.classifiers.trees.HoeffdingTree.FoundNode found(moa.classifiers.trees.HoeffdingTree.Node n) { return new moa.classifiers.trees.HoeffdingTree.FoundNode(n, this.parent, this.branch); }
    }
    // ---- step 1 of moving the protection into the leaf: the mark is kept next to the old notes and compared at every use; the notes still decide ----
    static boolean marked(moa.classifiers.trees.HoeffdingTree.Node n, long grace) {
        moa.classifiers.trees.HoeffdingTree.ActiveLearningNode a = (moa.classifiers.trees.HoeffdingTree.ActiveLearningNode) n;
        return ((LeafBlock) (Object) StoredHoeffdingTree.observers(a)).woken && a.getWeightSeen() - a.getWeightSeenAtLastSplitEvaluation() < grace; }
    boolean prot(Walk w, moa.classifiers.trees.HoeffdingTree.Node n) { boolean mark = this.policies.protection.protectedNow(this.leafView.at(n, w.tree, w.rec.timeout)); this.protChecks++; if (mark) this.protYes++; return mark; }
    final class Freezer {
        final double maxPromise, target; Freezer(double m, double t) { this.maxPromise = m; this.target = t; }
        BoundedTree only = TREE_SCOPE ? requester : null; double lo = 0, width = 0;   // the range being divided more finely
        void run() {
            rankings++; final int first = firstTree++; double need = committed() + this.target - budget; if (need <= 0) return;
            double[][] sum = new double[2][ROWS];   // leaves woken recently are taken only after all others
            new Walk() { void leaf(moa.classifiers.trees.HoeffdingTree.Node n) { boolean pr = n instanceof moa.classifiers.trees.HoeffdingTree.ActiveLearningNode && prot(this, n); if (!candidate(this, n)) return; sum[pr ? 1 : 0][row(rank(this, n))] += this.tree.freedByFreezing(n); } }.all(first);
            for (int pr = 0; pr < 2; pr++) {
                if (pr == 1 && (cause == 0 || cause == 3) && policies.protection.firm()) { protSpared++; return; }   // this growth can wait: the caller postpones it
                int cut = -1; double s = 0; for (int r = 0; r < ROWS; r++) { if (s + sum[pr][r] >= need) { cut = r; break; } s += sum[pr][r]; }
                if (cut < 0) { freeze(pr, Double.POSITIVE_INFINITY, 0, first); need -= s; continue; }   // all of these leaves are needed
                double below = low(cut), top = cut == 0 ? Double.MIN_VALUE : 2 * below;
                if (below >= 2) {   // a wide range: divide it into equal parts and look again
                    refinements++; this.lo = below; this.width = below / PARTS; double[] part = new double[PARTS]; final int prr = pr; final double hi = top;
                    new Walk() { void leaf(moa.classifiers.trees.HoeffdingTree.Node n) { if (!candidate(this, n) || (prot(this, n) ? 1 : 0) != prr) return; double p = rank(this, n); if (p >= lo && p < hi) part[(int) ((p - lo) / width)] += this.tree.freedByFreezing(n); } }.all(first);
                    for (int k = 0; k < PARTS; k++) { if (s + part[k] >= need || k == PARTS - 1) { below = this.lo + k * this.width; top = below + this.width; break; } s += part[k]; }
                }
                freeze(pr, below, 0, first); freeze(pr, top, 1, first); return;   // everything below the cut-off part, then the part itself until enough is free
            }
        }
        boolean candidate(Walk w, moa.classifiers.trees.HoeffdingTree.Node n) { return n instanceof moa.classifiers.trees.HoeffdingTree.ActiveLearningNode && (this.only == null || w.tree == this.only) && n.calculatePromise() < this.maxPromise; }
        void freeze(int pr, double limit, int last, int first) {
            if (limit <= 0 || fits(this.target)) return;
            new Walk() { void leaf(moa.classifiers.trees.HoeffdingTree.Node n) {
                if (!candidate(this, n) || rank(this, n) >= limit || (prot(this, n) ? 1 : 0) != pr) return;
                frozenLevel = Math.max(frozenLevel, n.calculatePromise()); if (pr == 1) protFrozenBy[cause]++; this.tree.freeze(found(n)); frozen++; frozenBy[cause]++; if (fits(target)) this.stop = true; } }.all(first);
        }
    }
    // counters: what becomes of woken leaves
    public long wokenSplit = 0, wokenRefrozen = 0, wokenRefrozenProtected = 0, wokenRefrozenNoRecord = 0, resBack = 0, wakeStoppedFull = 0;
    final class Waker {
        final WakeCost cost = policies.wakeCost; final WakeAdmission admission = policies.admission; final double high = policies.levels.high();
        double held = 0;   // what this round has kept aside without charging it
        final double kept = policies.levels.keptFree(forest);
        void run() {
            final long[] cnt = new long[ROWS]; this.cost.begin();
            new Walk() { void leaf(moa.classifiers.trees.HoeffdingTree.Node n) {
                if (n instanceof moa.classifiers.trees.HoeffdingTree.InactiveLearningNode) { if (admission.admit(leafView.at(n, this.tree, this.rec.timeout), forest)) cnt[row(n.calculatePromise())]++; else wakeNotAdmitted++; }
                else cost.observe(leafView.at(n, this.tree, this.rec.timeout)); } }.all(0);
            long frozenNow = 0; for (long c : cnt) frozenNow += c; if (frozenNow == 0) return; wakeRankings++;
            final int first = firstTree++;
            BoundedTree any = null; for (TreeRec r : trees.values()) if (r.tree != null) { any = r.tree; break; } if (any == null) return;
            forest.tree = any; if (LeafBlock.RES < 0) LeafBlock.RES = this.cost.reserved(forest);
            double room = this.cost.fitting(forest, this.high * budget - committed() - this.kept); int cut = ROWS; while (cut > 0 && room >= 0) room -= cnt[--cut];   // from the top: the range in which the room runs out
            wakeRange(cut + 1, ROWS - 1, first); wakeRange(cut, cut, first);
        }
        void wakeRange(int from, int to, int first) {
            if (from > to) return;
            new Walk() { void leaf(moa.classifiers.trees.HoeffdingTree.Node n) {
                if (!(n instanceof moa.classifiers.trees.HoeffdingTree.InactiveLearningNode)) return; int r = row(n.calculatePromise()); if (r < from || r > to) return;
                if (!admission.admit(leafView.at(n, this.tree, this.rec.timeout), forest)) { wakeNotAdmitted++; return; }
                forest.tree = this.tree; double need = cost.needed(forest); if (committed() + kept + held + need > high * budget) { wakeStoppedFull++; this.stop = true; return; }   // the base decides: it must fit
                Object x = this.tree.wake(found(n));
                if (x instanceof moa.classifiers.trees.HoeffdingTree.ActiveLearningNode) { StoredHoeffdingTree.setBlock((moa.classifiers.trees.HoeffdingTree.ActiveLearningNode) x, LeafBlock.EMPTY_WOKEN);
                    if (LeafBlock.RES != 0) { this.rec.bytes += LeafBlock.RES; site = "reservation"; noteCommitted(); site = "other"; } held += cost.heldBack(forest); }
                woken++; policies.levels.woken(); } }.all(first);
        }
    }

    /** Makes room for need bytes by freezing leaves less promising than maxPromise; true if it then fits. */
    boolean makeRoom(double need, double maxPromise) {
        this.makeRooms++; this.roomCalls[this.cause]++; deleteDead(); shrink(); if (fits(need)) return true;
        if (NO_FREEZE) return false;
        // batch: free down to the LOW watermark (the one wakes use), not just enough for this item, so the forest-wide scan and the
        // table clean-up run once per batch instead of once per commitment (standard low/high watermark reclaim)
        double target = need + (1 - this.policies.levels.low()) * this.budget;
        if (SORTED) { for (Object[] a : activeLeaves(maxPromise)) { ((BoundedTree) a[0]).freeze((moa.classifiers.trees.HoeffdingTree.FoundNode) a[1]); this.frozen++; this.frozenBy[this.cause]++; if (fits(target)) break; } }
        else new Freezer(maxPromise, target).run();
        deleteDead(); shrink(); return fits(need);
    }

    /** Table full and cannot grow: freeze the least promising leaves until their entries bring the load to half the maximum. */
    void entryRoom() {
        if (NO_FREEZE) { this.makeRooms++; this.roomCalls[4]++; deleteDead(); return; }
        this.makeRooms++; this.roomCalls[4]++; int target = (this.cap >>> 3) * 3; long freed = 0, want = this.size - target;
        for (Object[] a : activeLeaves(Double.POSITIVE_INFINITY)) { freed += ((BoundedTree) a[0]).freeze((moa.classifiers.trees.HoeffdingTree.FoundNode) a[1]); this.frozen++; this.frozenBy[4]++; if (freed >= want) break; }
        deleteDead();
    }

    /** Memory was released: wake the most promising frozen leaves while their cost fits. */
    void wake() {
        if (!this.bounded || NO_FREEZE) return;
        boolean drop = this.treeDropped; this.treeDropped = false; if (!this.policies.trigger.wakeNow(drop)) { this.wakeRoundsSkipped++; return; }
        if (committed() + this.policies.levels.keptFree(this.forest) > this.policies.levels.low() * this.budget) return;
        double maxLoad = (this.cap >>> 2) * 3; boolean canGrow = this.cap < this.maxCap && committed() + 32L * this.cap <= this.budget;
        if (!canGrow && this.size > this.policies.levels.low() * maxLoad) return;   // the table, not the bytes, is what binds: same watermarks on its load
        if (!SORTED) { new Waker().run(); this.frozenLevel = -1; return; }
        List<Object[]> L = new ArrayList<>(); long act = 0, entries = this.size;
        for (TreeRec r : this.trees.values()) if (r.tree != null) for (moa.classifiers.trees.HoeffdingTree.FoundNode f : r.tree.learningNodes()) {
            if (f.node instanceof moa.classifiers.trees.HoeffdingTree.InactiveLearningNode) L.add(new Object[]{r, f, f.node.calculatePromise()}); else act++; }
        if (L.isEmpty()) return; L.sort((a, b) -> Double.compare((Double) b[2], (Double) a[2]));
        double perEntry = 16.0 * 4 / 3, avgEntries = act > 0 ? (double) entries / act : 0, est = this.size;
        // wake-cost stats per tree: one walk per tree, then updated per woken leaf (was one whole-tree walk per woken leaf: quadratic)
        java.util.IdentityHashMap<TreeRec, double[]> ws = new java.util.IdentityHashMap<>();
        for (Object[] a : L) { TreeRec r = (TreeRec) a[0]; double[] st = ws.computeIfAbsent(r, q -> q.tree.wakeStats()); double cost = r.tree.wakeCost(st) + avgEntries * perEntry; if (committed() + cost > this.policies.levels.high() * this.budget) break;
            if (!canGrow) { est += avgEntries; if (est > this.policies.levels.high() * maxLoad) break; }
            Object n = r.tree.wake((moa.classifiers.trees.HoeffdingTree.FoundNode) a[1]); if (n instanceof moa.classifiers.trees.HoeffdingTree.ActiveLearningNode) { st[0] += r.tree.extraOf(n); st[1]++; }
            if (n instanceof moa.classifiers.trees.HoeffdingTree.ActiveLearningNode) { if (LeafBlock.RES < 0) { this.forest.tree = r.tree; LeafBlock.RES = this.policies.wakeCost.reserved(this.forest); } StoredHoeffdingTree.setBlock((moa.classifiers.trees.HoeffdingTree.ActiveLearningNode) n, LeafBlock.EMPTY_WOKEN); r.bytes += LeafBlock.RES; } this.woken++; }
    }

    /** A tree's nodes are gone (reset by its owner, or dropped): release its ledger bytes and observers, then wake leaves. */
    void treeDied(int t) { TreeRec r = this.trees.remove(t); if (r == null) return; kill(r); if (this.bounded) { deleteDead(); this.wakeDue = true; this.treeDropped = true; } }
    void kill(TreeRec r) { if (r.tree != null) r.tree.releaseAll(); else this.dead.addAll(r.obs); this.deadTrees++; }

    boolean hasRoom() { return this.size + 1 <= (this.cap >>> 2) * 3; }
    void insert(long k, double v) { int i = home(k); while (this.keys[i] != 0) i = (i + 1) & (this.cap - 1); this.keys[i] = k; this.vals[i] = v; this.size++; }
    void rebuild(int c) {
        long[] k0 = this.keys; double[] v0 = this.vals; alloc(c);
        for (int i = 0; i < k0.length; i++) if (k0[i] != 0 && !this.dead.contains(obsOf(k0[i]))) insert(k0[i], v0[i]);
        if (!this.dead.isEmpty() && !this.spill.isEmpty()) this.spill.keySet().removeIf(k -> this.dead.contains(obsOf(k)));
    }

    // observer and tree lifetimes
    int newTree(boolean mortal, long timeout) { int t = this.nextTree++; this.trees.put(t, new TreeRec(mortal, timeout, this.now)); return t; }
    void touch(int t) { TreeRec r = this.trees.get(t); if (r != null) r.lastTouch = this.now; }
    void observerBorn(int tree, long id) { TreeRec r = this.trees.get(tree); if (r != null && r.tree == null) r.obs.add(id); }   // trees that can list their own observers keep no list
    void observerDied(long id) { this.dead.add(id); this.deletedObservers++; }
    /** Once per stream instance: trees dropped silently by the host (not trained for one grace period) die with their observers. */
    public void tick() {
        this.now++; this.requester = null; { long fx = fixedNow(); if (fx > this.fixedPeak) this.fixedPeak = fx; }   // tick runs outside any tree's learning
        Iterator<TreeRec> it = this.trees.values().iterator();
        boolean died = false;
        if (census() != null) releaseDropped();   // ARF: read from the learner which trees it holds
        else while (it.hasNext()) { TreeRec r = it.next(); if (r.mortal && this.now - r.lastTouch > r.timeout) { kill(r); it.remove(); died = true; } }
        if (died && this.bounded) { deleteDead(); this.wakeDue = true; this.treeDropped = true; }
        if (this.bounded && (this.shellDirty || this.now % 1000 == 0 || (this.now < 1000 && (this.now & (this.now - 1)) == 0))) { measureShell();   // early on at 1, 2, 4, 8, ...: the parts outside the trees are completed during the first records
            this.wakeDue = true; }
        else if (this.bounded) countFixed();
        if (this.bounded && this.wakeDue) { this.wakeDue = false; wake(); }
    }

    public String causesAndOver() { return causes() + "\n" + overLine(); }
    public String causes() {
        StringBuilder b = new StringBuilder("CAUSES");
        for (int i = 0; i < 5; i++) b.append(',').append(CAUSES[i]).append("_frozen=").append(this.frozenBy[i]).append(',').append(CAUSES[i]).append("_requests=").append(this.roomCalls[i]);
        return b.append(",policies=").append(this.policies).append(",lost_growth=").append(LeafBlock.lostGrowth).append(",lost_charges=").append(this.lostCharges).append(",own_memory=").append(ownCountedNow()).append(",dropped_at_once=").append(this.droppedAtOnce).append(",ref_bytes=").append(LeafBlock.ref()).append(",shared_arrays=").append(this.marginShared).append(",own_state_counted=").append(this.ownCounted).append(",criterion_charged=").append(this.criterionCharged).append(",audits=").append(this.audits).append(",unit=").append(this.unit).append(",drift_over_max=").append(this.driftOverMax).append(",drift_under_max=").append(this.driftUnderMax).append(",drift_abs_mean=").append(this.audits > 0 ? this.driftAbsSum / this.audits : 0).append(",reserve_fixed=").append(this.shellReserve).append(",wake_rounds_skipped=").append(this.wakeRoundsSkipped).append(",fixed_peak=").append(this.fixedPeak).append(",prot_spared=").append(this.protSpared).append(",prot_frozen_by=").append(java.util.Arrays.toString(this.protFrozenBy).replace(", ", "/")).append(",not_admitted=").append(this.wakeNotAdmitted).append(",woken_split=").append(this.wokenSplit).append(",woken_refrozen=").append(this.wokenRefrozen).append(",refrozen_protected=").append(this.wokenRefrozenProtected).append(",refrozen_no_record=").append(this.wokenRefrozenNoRecord).append(",reserve=").append(LeafBlock.RES).append(",reserve_back=").append(this.resBack).append(",reserve_exceeded=").append(LeafBlock.resExceeded).append(",reserve_exceeded_max=").append(LeafBlock.resExceededMax).append(",prot_checks=").append(this.protChecks).append(",prot_yes=").append(this.protYes).append("").append(",rankings=").append(this.rankings).append(",refinements=").append(this.refinements).append(",wake_rankings=").append(this.wakeRankings).append(",splits=").append(this.splitsDone).append(",leaves_by_split=").append(this.leavesBySplit).append(",leaves_unseen_branch=").append(this.leavesUnseen)
            .append(",observers=").append(this.observersCharged).append(",trees=").append(this.treesRegistered).append(",woken=").append(this.woken).append(",activations=").append(this.activations).append(",deactivations=").append(this.deactivations).append(",freeze_not_attached=").append(this.freezeNotAttached).append(",freeze_scope=").append(FREEZE).append(",no_requester=").append(this.noRequester).append(",child_list_charged=").append(this.childListCharged).append(",refused_charged=").append(this.refusedCharged).append(",detector_row_bytes=").append(ROW).toString();
    }
    public String line() {
        return String.format(Locale.ROOT, "STORE,bounded=%b,budget=%d,cap=%d,size=%d,max_size=%d,spill=%d,spill_writes=%d,rebuilds=%d,dead_trees=%d,observer_deaths=%d,bytes=%d,committed=%d,max_committed=%d,refused_splits=%d,frozen=%d,woken=%d,dropped_entries=%d,shrinks=%d,make_rooms=%d,shell=%d,shell_measures=%d,refused_leaves=%d",
            this.bounded, this.budget, this.cap, this.size, this.maxSize, this.spill.size(), this.spillWrites, this.rebuilds, this.deadTrees, this.deletedObservers, bytes(),
            committed(), this.maxCommitted, this.refusedSplits, this.frozen, this.woken, this.droppedEntries, this.shrinks, this.makeRooms, this.shell, this.shellMeasures, this.refusedLeaves);
    }
}
