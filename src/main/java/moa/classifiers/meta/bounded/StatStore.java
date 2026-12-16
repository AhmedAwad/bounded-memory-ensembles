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
    public StatStore(long budgetBytes, boolean bounded) { this.budget = budgetBytes; this.bounded = bounded; this.maxCap = (int) Math.min(1 << 30, Math.max(1024, Long.highestOneBit(budgetBytes / 16))); alloc(1024); }

    void alloc(int c) { this.cap = c; this.log = Integer.numberOfTrailingZeros(c); this.keys = new long[c]; this.vals = new double[c]; this.size = 0; }
    int home(long k) { return (int) (mix(k) >>> (64 - this.log)); }
    /** SplitMix64 finaliser (same function the runs used). */
    static long mix(long z) { z = (z ^ (z >>> 30)) * 0xBF58476D1CE4E5B9L; z = (z ^ (z >>> 27)) * 0x94D049BB133111EBL; return z ^ (z >>> 31); }
    static long key(long obs, int slot) { return (1L << 63) | ((obs & 0x7FFFFFFFFFL) << 24) | (slot & 0xFFFFFF); }
    static long obsOf(long k) { return (k >>> 24) & 0x7FFFFFFFFFL; }
    static long newObserverId() { return OBS_IDS.incrementAndGet(); }

    public long bytes() { return 16L * this.cap + 48L * this.spill.size(); }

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
    long others() { return nodeBytes() + this.shell + this.pendingShell + this.shellReserve; }
    public long committed() { return 16L * this.cap + others() + 64L * this.wokenAt.size(); }   // 64 B per protection record

    // ---- hysteresis (standard anti-thrashing; fixed fractions of the budget, no stream-specific values) ----
    // wake frozen leaves only when committed <= LOW of the budget, and only up to HIGH; a woken leaf is not frozen again for one
    // grace period of its tree unless nothing else can be frozen; wakes run at most once per instance, after a release.
    static final double LOW = 0.90, HIGH = 0.95;
    // ---- ablations (-Dbme.freeze=forest|tree|none; default forest = the method) ----
    // tree (A): FREEZING only within the requesting tree (the tree learning now); waking unchanged (forest-wide, by promise); commitments with no requesting tree
    //           (shell growth measured in tick) fall back to the whole forest and are counted in noRequester.
    // none (C): no freezing and no waking; a commitment that does not fit after deleting dead entries is refused (postponed).
    public static final String FREEZE = System.getProperty("bme.freeze", "forest");
    static final boolean TREE_SCOPE = FREEZE.equals("tree"), NO_FREEZE = FREEZE.equals("none");
    static { if (!TREE_SCOPE && !NO_FREEZE && !FREEZE.equals("forest")) throw new IllegalArgumentException("bme.freeze=" + FREEZE); }
    public BoundedTree requester; public long noRequester = 0; public long refusedCharged = 0;   // refused observers kept by MOA in live leaves, charged (leak fix)
    java.util.IdentityHashMap<Object, double[]> wokenAt = new java.util.IdentityHashMap<>();   // woken leaf -> {its weight seen at wake, grace period}
    boolean wakeDue = false;
    /** Protected until the leaf itself has learned one grace period of weight since it was woken. */
    boolean isProtected(Object node) { double[] w = this.wokenAt.get(node); return w != null && ((moa.classifiers.trees.HoeffdingTree.ActiveLearningNode) node).getWeightSeen() - w[0] < w[1]; }

    // ---- the model outside the tree nodes (stream header, ensemble objects, drift detectors, tree objects): measured, never assumed ----
    Object model; public long shell = 0, pendingShell = 0, shellMeasures = 0; boolean shellDirty = true;
    public void attach(Object model) { this.model = model; this.shellDirty = true; }
    /** Size of the model with every tree's nodes detached: cheap (no nodes are walked). */
    void measureShell() {
        if (this.model == null) return; List<BoundedTree> T = new ArrayList<>(); List<Object> R = new ArrayList<>();
        for (TreeRec r : this.trees.values()) if (r.tree != null) { T.add(r.tree); R.add(r.tree.detachRoot()); }
        long before = this.shell;
        try { this.shell = moa.core.SizeOf.fullSizeOf(this.model); } finally { for (int i = 0; i < T.size(); i++) T.get(i).reattachRoot(R.get(i)); }
        if (this.shellMeasures > 0) {
            if (this.newTreesSinceMeasure > 0) this.perTreeShell = Math.max(this.perTreeShell, (this.shell - before - this.detSince) / this.newTreesSinceMeasure);   // largest seen
            else this.shellReserve = Math.max(this.shellReserve, this.shell - before - this.detSince);   // growth not already charged as detector rows   // largest growth between two measurements (detectors)
        }
        { long r = detectorRows(); if (r >= 0) this.rowsBase = r; this.detSince = 0; }   // the measurement includes the detectors as they are now
        this.newTreesSinceMeasure = 0; this.pendingShell = 0; this.shellDirty = false; this.shellMeasures++; this.site = "shell_measure"; noteCommitted(); this.site = "other";
        if (committed() > this.budget) { this.cause = 2; makeRoom(0, Double.POSITIVE_INFINITY); }   // growth outside the trees: make room at once
    }
    // ---- detector windows (shell fix 2026-12-15): ARF's ADWIN drift/warning detectors grow between shell measurements
    // (one bucket row at a time, fastest early). Their growth is charged as it happens: rows counted every instance,
    // each new row charged at its measured size; shrinking is credited only at the next measurement (conservative).
    static final boolean DETECTORS = !Boolean.getBoolean("bme.noDetectorCharge");
    static java.lang.reflect.Field fEns, fDrift, fWarn, fBkg, fAdwin, fRow; static long ROW = -1;
    long rowsBase = 0, detSince = 0; public long detectorCharged = 0;
    static void initDetectorFields() throws Exception {
        if (fEns != null) return;
        fEns = moa.classifiers.meta.AdaptiveRandomForest.class.getDeclaredField("ensemble");
        Class<?> bl = Class.forName("moa.classifiers.meta.AdaptiveRandomForest$ARFBaseLearner");
        fDrift = bl.getDeclaredField("driftDetectionMethod"); fWarn = bl.getDeclaredField("warningDetectionMethod"); fBkg = bl.getDeclaredField("bkgLearner");
        fAdwin = moa.classifiers.core.driftdetection.ADWINChangeDetector.class.getDeclaredField("adwin");
        fRow = moa.classifiers.core.driftdetection.ADWIN.class.getDeclaredField("lastBucketRow");
        for (java.lang.reflect.Field f : new java.lang.reflect.Field[]{fEns, fDrift, fWarn, fBkg, fAdwin, fRow}) f.setAccessible(true);
        // bytes of one bucket row, measured: largest size increase per added row while feeding a fresh ADWIN
        moa.classifiers.core.driftdetection.ADWIN w = new moa.classifiers.core.driftdetection.ADWIN(); long s0 = moa.core.SizeOf.fullSizeOf(w); int r0 = fRow.getInt(w); long best = 0;
        java.util.Random rnd = new java.util.Random(1);
        for (int i = 0; i < 200000; i++) { w.setInput(rnd.nextInt(2)); int r = fRow.getInt(w); if (r > r0) { long s = moa.core.SizeOf.fullSizeOf(w); best = Math.max(best, (s - s0) / (r - r0)); s0 = s; r0 = r; } }
        ROW = best;
    }
    /** Total bucket rows of all ADWIN detectors in an ARF model (incl. background learners); -1 if not ARF. */
    long detectorRows() {
        if (!DETECTORS || !(this.model instanceof moa.classifiers.meta.AdaptiveRandomForest)) return -1;
        try { initDetectorFields(); Object[] E = (Object[]) fEns.get(this.model); if (E == null) return 0; long rows = 0;
            for (Object l : E) for (Object x = l; x != null; x = fBkg.get(x)) for (java.lang.reflect.Field f : new java.lang.reflect.Field[]{fDrift, fWarn}) {
                Object d = f.get(x); if (d instanceof moa.classifiers.core.driftdetection.ADWINChangeDetector) { Object a = fAdwin.get(d); if (a != null) rows += fRow.getInt(a) + 1; } }
            return rows; } catch (Exception e) { throw new RuntimeException(e); }
    }
    void chargeDetectors() {
        long r = detectorRows(); if (r < 0) return;
        if (r > this.rowsBase) { long d = (r - this.rowsBase) * ROW; this.pendingShell += d; this.detectorCharged += d; this.detSince += d; this.rowsBase = r;
            this.site = "detector"; noteCommitted(); this.site = "other"; if (committed() > this.budget) { this.cause = 2; makeRoom(0, Double.POSITIVE_INFINITY); } }
    }
    /** Diagnostic (gap analysis): true size of the model outside the tree nodes now, no state changed. */
    public long trueShellNow() { if (this.model == null) return -1; List<BoundedTree> T = new ArrayList<>(); List<Object> R = new ArrayList<>();
        for (TreeRec r : this.trees.values()) if (r.tree != null) { T.add(r.tree); R.add(r.tree.detachRoot()); }
        try { return moa.core.SizeOf.fullSizeOf(this.model); } finally { for (int i = 0; i < T.size(); i++) T.get(i).reattachRoot(R.get(i)); } }
    public long ledgerShell() { return this.shell + this.pendingShell + this.shellReserve; }
    public long ledgerNodes() { return nodeBytes(); }
    /** Estimated shell of one more tree, until the next measurement. */
    long perTreeShell = -1, newTreesSinceMeasure = 0; public long shellReserve = 0;   // measured increase of the shell when trees were last added (shared parts, e.g. the header, are not repeated)
    double treeShell() { double first = this.trees.isEmpty() ? this.shell : (double) this.shell / this.trees.size(); return this.perTreeShell >= 0 ? this.perTreeShell : first; }
    boolean fits(double need) { return committed() + need <= this.budget; }
    public String site = "other"; public final java.util.TreeMap<String, long[]> overBy = new java.util.TreeMap<>();   // diagnostics: which charge took the ledger over the budget
    long[] lastParts = null; int dbgPrinted = 0;
    long[] parts() { return new long[]{16L * this.cap, nodeBytes(), this.shell, this.pendingShell, this.shellReserve, 64L * this.wokenAt.size()}; }
    void noteCommitted() { long[] p = parts(); long c0 = 0; for (long x : p) c0 += x;
        if (this.bounded && c0 > this.budget && this.lastParts != null && this.dbgPrinted < 8) { long l = 0; for (long x : this.lastParts) l += x;
            if (l <= this.budget) { this.dbgPrinted++; System.err.println("DBG over at " + this.site + " now=" + java.util.Arrays.toString(p) + " last=" + java.util.Arrays.toString(this.lastParts)); } }
        this.lastParts = p;
        long c = committed(); if (c > this.maxCommitted) this.maxCommitted = c;
        if (this.bounded && c > this.budget) { long[] o = this.overBy.computeIfAbsent(this.site, k -> new long[2]); o[0]++; o[1] = Math.max(o[1], c - this.budget); } }
    void charge(int tree, double delta) { TreeRec r = this.trees.get(tree); if (r != null) { r.bytes += Math.round(delta); noteCommitted(); } }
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
                if (f.node instanceof moa.classifiers.trees.HoeffdingTree.ActiveLearningNode) { double p = f.node.calculatePromise(); boolean pr = isProtected(f.node); if (pr) keep.put(f.node, this.wokenAt.get(f.node)); if (p < maxPromise) L.add(new Object[]{r.tree, f, p, pr}); }
        this.wokenAt = keep;   // records of leaves no longer active or no longer protected are dropped
        L.sort((a, b) -> { int c = Boolean.compare((Boolean) a[3], (Boolean) b[3]); return c != 0 ? c : Double.compare((Double) a[2], (Double) b[2]); });   // unprotected first
        return L;
    }

    /** Makes room for need bytes by freezing leaves less promising than maxPromise; true if it then fits. */
    boolean makeRoom(double need, double maxPromise) {
        this.makeRooms++; this.roomCalls[this.cause]++; deleteDead(); shrink(); if (fits(need)) return true;
        if (NO_FREEZE) return false;
        // batch: free down to the LOW watermark (the one wakes use), not just enough for this item, so the forest-wide scan and the
        // table clean-up run once per batch instead of once per commitment (standard low/high watermark reclaim)
        double target = need + (1 - LOW) * this.budget;
        for (Object[] a : activeLeaves(maxPromise)) { ((BoundedTree) a[0]).freeze((moa.classifiers.trees.HoeffdingTree.FoundNode) a[1]); this.frozen++; this.frozenBy[this.cause]++; if (fits(target)) break; }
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
        if (!this.bounded || NO_FREEZE || committed() > LOW * this.budget) return;
        double maxLoad = (this.cap >>> 2) * 3; boolean canGrow = this.cap < this.maxCap && committed() + 32L * this.cap <= this.budget;
        if (!canGrow && this.size > LOW * maxLoad) return;   // the table, not the bytes, is what binds: same watermarks on its load
        List<Object[]> L = new ArrayList<>(); long act = 0, entries = this.size;
        for (TreeRec r : this.trees.values()) if (r.tree != null) for (moa.classifiers.trees.HoeffdingTree.FoundNode f : r.tree.learningNodes()) {
            if (f.node instanceof moa.classifiers.trees.HoeffdingTree.InactiveLearningNode) L.add(new Object[]{r, f, f.node.calculatePromise()}); else act++; }
        if (L.isEmpty()) return; L.sort((a, b) -> Double.compare((Double) b[2], (Double) a[2]));
        double perEntry = 16.0 * 4 / 3, avgEntries = act > 0 ? (double) entries / act : 0, est = this.size;
        // wake-cost stats per tree: one walk per tree, then updated per woken leaf (was one whole-tree walk per woken leaf: quadratic)
        java.util.IdentityHashMap<TreeRec, double[]> ws = new java.util.IdentityHashMap<>();
        for (Object[] a : L) { TreeRec r = (TreeRec) a[0]; double[] st = ws.computeIfAbsent(r, q -> q.tree.wakeStats()); double cost = r.tree.wakeCost(st) + avgEntries * perEntry + 64; if (committed() + cost > HIGH * this.budget) break;
            if (!canGrow) { est += avgEntries; if (est > HIGH * maxLoad) break; }
            Object n = r.tree.wake((moa.classifiers.trees.HoeffdingTree.FoundNode) a[1]); if (n instanceof moa.classifiers.trees.HoeffdingTree.ActiveLearningNode) { st[0] += r.tree.extraOf(n); st[1]++; }
            if (n instanceof moa.classifiers.trees.HoeffdingTree.ActiveLearningNode) this.wokenAt.put(n, new double[]{((moa.classifiers.trees.HoeffdingTree.ActiveLearningNode) n).getWeightSeen(), r.timeout}); this.woken++; }
    }

    /** A tree's nodes are gone (reset by its owner, or dropped): release its ledger bytes and observers, then wake leaves. */
    void treeDied(int t) { TreeRec r = this.trees.remove(t); if (r == null) return; kill(r); this.shellDirty = true; if (this.bounded) { deleteDead(); this.wakeDue = true; } }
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
        this.now++; this.requester = null;   // tick runs outside any tree's learning
        Iterator<TreeRec> it = this.trees.values().iterator();
        boolean died = false;
        while (it.hasNext()) { TreeRec r = it.next(); if (r.mortal && this.now - r.lastTouch > r.timeout) { kill(r); it.remove(); died = true; } }
        if (died) this.shellDirty = true;
        if (died && this.bounded) { deleteDead(); this.wakeDue = true; }
        if (this.bounded && (this.shellDirty || this.now % 1000 == 0)) { measureShell(); this.wakeDue = true; }
        else if (this.bounded) chargeDetectors();
        if (this.bounded && this.wakeDue) { this.wakeDue = false; wake(); }
    }

    public String causesAndOver() { return causes() + "\n" + overLine(); }
    public String causes() {
        StringBuilder b = new StringBuilder("CAUSES");
        for (int i = 0; i < 5; i++) b.append(',').append(CAUSES[i]).append("_frozen=").append(this.frozenBy[i]).append(',').append(CAUSES[i]).append("_requests=").append(this.roomCalls[i]);
        return b.append(",splits=").append(this.splitsDone).append(",leaves_by_split=").append(this.leavesBySplit).append(",leaves_unseen_branch=").append(this.leavesUnseen)
            .append(",observers=").append(this.observersCharged).append(",trees=").append(this.treesRegistered).append(",woken=").append(this.woken).append(",activations=").append(this.activations).append(",deactivations=").append(this.deactivations).append(",freeze_not_attached=").append(this.freezeNotAttached).append(",freeze_scope=").append(FREEZE).append(",no_requester=").append(this.noRequester).append(",refused_charged=").append(this.refusedCharged).append(",detector_charged=").append(this.detectorCharged).append(",detector_row_bytes=").append(ROW).toString();
    }
    public String line() {
        return String.format(Locale.ROOT, "STORE,bounded=%b,budget=%d,cap=%d,size=%d,max_size=%d,spill=%d,spill_writes=%d,rebuilds=%d,dead_trees=%d,observer_deaths=%d,bytes=%d,committed=%d,max_committed=%d,refused_splits=%d,frozen=%d,woken=%d,dropped_entries=%d,shrinks=%d,make_rooms=%d,shell=%d,shell_measures=%d,refused_leaves=%d",
            this.bounded, this.budget, this.cap, this.size, this.maxSize, this.spill.size(), this.spillWrites, this.rebuilds, this.deadTrees, this.deletedObservers, bytes(),
            committed(), this.maxCommitted, this.refusedSplits, this.frozen, this.woken, this.droppedEntries, this.shrinks, this.makeRooms, this.shell, this.shellMeasures, this.refusedLeaves);
    }
}
