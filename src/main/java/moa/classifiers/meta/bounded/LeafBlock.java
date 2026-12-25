package moa.classifiers.meta.bounded;

import java.util.Arrays;
import java.util.Random;
import com.yahoo.labs.samoa.instances.Instance;
import moa.classifiers.core.attributeclassobservers.AttributeClassObserver;
import moa.classifiers.trees.ARFHoeffdingTree;
import moa.classifiers.trees.HoeffdingTree;
import moa.core.AutoExpandVector;
import moa.core.GaussianEstimator;

/**
 * PROTOTYPE. All statistics of one leaf in one array per class, each number stored once. It takes the place of MOA's list of observers
 * in the leaf; get(i) hands out one shared reader (NumCursor, NomCursor) set to this leaf and attribute, so MOA's leaf code is unchanged.
 * Array of class c: [weight | mean, variance sum, min, max per numeric attribute | one count per value of each nominal attribute with at
 * most DENSE values | own weight per numeric attribute, only after a missing value]. Nominal attributes with more values: per class a
 * sorted list of the values seen and their counts. Schema and readers are static: one model per JVM (as in the runner).
 */
public final class LeafBlock extends AutoExpandVector<AttributeClassObserver> {
    private static final long serialVersionUID = 1L;
    static final int DENSE = 16;
    // ---- schema, shared by all leaves ----
    static boolean sharedCounted = false, emptyCounted = false;
    /** Growth of a block that was not open for learning: it could not be counted. Must stay 0; printed with every run. */
    static long lostGrowth = 0;
    /** Bytes of one reference (4 with compressed references, 8 with heaps of about 32 GB or more): measured, not assumed. */
    static long REF = -1; static long ref() { if (REF < 0) REF = Math.round((moa.core.SizeOf.fullSizeOf(new Object[1024]) - 16) / 1024.0); return REF; }
    static int C = 0, NA = 0; static boolean[] NOMINAL; static int[] CARD; static boolean ANYNOM; static short[] ALL; static int[] ALLOFF;
    static void schema(Instance inst) {
        if (C > 0) return; NA = inst.numAttributes() - 1; NOMINAL = new boolean[NA]; CARD = new int[NA]; ALL = new short[NA];
        for (int i = 0; i < NA; i++) { NOMINAL[i] = inst.attribute(i).isNominal(); ANYNOM |= NOMINAL[i]; CARD[i] = NOMINAL[i] ? inst.attribute(i).numValues() : 0; ALL[i] = (short) i; }
        ALLOFF = offsets(ALL); C = inst.numClasses();
    }
    /** Position of each attribute's numbers: rank among the numeric ones, start in the dense counts, or number of the sparse list. */
    static int[] offsets(short[] at) { if (!ANYNOM) return null; int[] o = new int[at.length]; int n = 0, d = 0, b = 0; for (int p = 0; p < at.length; p++) { int a = at[p]; o[p] = !NOMINAL[a] ? n++ : CARD[a] <= DENSE ? (d += CARD[a]) - CARD[a] : b++; } return o; }

    // ---- one leaf ----
    short[] att; int[] off; double[][] num; int[][] bk; double[][] bv; int nNum, nDense; boolean own;

    // ---- the leaf that learns now ----
    static BoundedTree tree; static long stamp = 0, counted = -1; static LeafBlock learning; static short[] pending; static boolean pendingOwn; static double before;
    static final NumCursor NUM = new NumCursor(); static final NomCursor NOM = new NomCursor();
    static long listBytes = 0;

    /** Called before a leaf learns: chooses ARF's attribute subset exactly as MOA would (same random draws), looks for missing values. */
    static void begin(BoundedTree t, LeafBlock b, HoeffdingTree.ActiveLearningNode node, Instance inst, Random rnd) {
        if (b == EMPTY || b == EMPTY_WOKEN) { if (OBJ < 0) OBJ = moa.core.SizeOf.fullSizeOf(new LeafBlock()); tree = t; boolean w = b.woken; { long d = w ? Math.max(OBJ, RES) - Math.max(0, RES) : OBJ; if (d > 0) t.statsGrow(d); } b = new LeafBlock(); b.woken = w; b.everWoken = w; StoredHoeffdingTree.setBlock(node, b); }   // a woken leaf has its block reserved already
        tree = t; learning = b; stamp++;
        short[] a = b.att;
        if (a == null) { pending = a = node instanceof ARFHoeffdingTree.RandomLearningNode ? subset((ARFHoeffdingTree.RandomLearningNode) node, inst, rnd) : ALL; pendingOwn = false; }
        if (!emptyCounted) { emptyCounted = true; t.sharedGrew(moa.core.SizeOf.fullSizeOf(EMPTY) + moa.core.SizeOf.fullSizeOf(EMPTY_WOKEN)); }   // once per model, for every learner: the two shared empty blocks (a leaf's own count leaves them out)
        if (a == ALL && !sharedCounted) { sharedCounted = true; t.sharedGrew(arr(2L * NA) + (ALLOFF == null ? 0 : arr(4L * ALLOFF.length))); }   // once per model: the two arrays that describe "all attributes"
        if (!b.own) for (short i : a) if (!NOMINAL[i] && Double.isNaN(inst.value(i))) { if (b.att == null) pendingOwn = true; else b.toOwn(); break; }
    }
    static final java.lang.reflect.Field LIST, NLIST;
    static { try { LIST = ARFHoeffdingTree.RandomLearningNode.class.getDeclaredField("listAttributes"); LIST.setAccessible(true); NLIST = ARFHoeffdingTree.RandomLearningNode.class.getDeclaredField("numAttributes"); NLIST.setAccessible(true); } catch (Exception e) { throw new RuntimeException(e); } }
    /** MOA from 2024.07.0 on chooses and uses a leaf's attributes differently (ARFHoeffdingTree.RandomLearningNode.learnFromInstance):
     *  it draws them without replacement from a list and uses ALL of them; earlier versions draw by rejection and leave the last one out.
     *  Recognised by a method that exists only from that version on. */
    static final boolean ARF_USES_ALL_DRAWN = hasMethod(HoeffdingTree.class, "getTreeRoot");
    static boolean hasMethod(Class<?> c, String name) { for (java.lang.reflect.Method m : c.getMethods()) if (m.getName().equals(name)) return true; return false; }
    static short[] subset(ARFHoeffdingTree.RandomLearningNode n, Instance inst, Random rnd) {
        try { int m = NLIST.getInt(n); int[] l = (int[]) LIST.get(n); int all = inst.numAttributes() - 1;
            if (ARF_USES_ALL_DRAWN) {
                if (l == null) {
                    if (m >= all || m < 0) { m = all; NLIST.setInt(n, m); l = new int[m]; for (int j = 0; j < m; j++) l[j] = j; }
                    else { l = new int[m]; java.util.ArrayList<Integer> left = new java.util.ArrayList<>(); for (int j = 0; j < all; j++) left.add(j);
                        for (int j = 0; j < m; j++) { int r = rnd.nextInt(left.size()); l[j] = left.get(r); left.remove(r); } }
                    LIST.set(n, l); }
                listBytes = (16 + 4L * l.length + 7) / 8 * 8;
                short[] a = new short[l.length]; for (int j = 0; j < l.length; j++) a[j] = (short) l[j]; Arrays.sort(a); return a;
            }
            if (l == null) { l = new int[m]; for (int j = 0; j < m; j++) { boolean u = false; while (!u) { l[j] = rnd.nextInt(inst.numAttributes() - 1); u = true; for (int i = 0; i < j; i++) if (l[j] == l[i]) { u = false; break; } } } LIST.set(n, l); }
            listBytes = (16 + 4L * m + 7) / 8 * 8; short[] a = new short[m - 1]; for (int j = 0; j < m - 1; j++) a[j] = (short) l[j]; Arrays.sort(a); return a;   // MOA's loop leaves out the last one
        } catch (IllegalAccessException e) { throw new RuntimeException(e); }
    }

    // ---- leaves that have not learned yet share one empty block; a leaf gets its own at its first record ----
    static final LeafBlock EMPTY = new LeafBlock(), EMPTY_WOKEN = new LeafBlock(); static long OBJ = -1;
    /** Woken by the forest-wide limit and not yet through its first split check. A woken leaf without a record points to EMPTY_WOKEN: the pointer is the mark. */
    boolean woken; static { EMPTY_WOKEN.woken = true; EMPTY_WOKEN.everWoken = true; }
    boolean everWoken;   // for counting only: was woken at some time (kept for the leaf's life; second spare byte of the object)
    // ---- reservation: a woken leaf is charged its FULL block from the moment it is woken (it is let in only if it fits completely);
    // what it has not used by its first split check is given back. RES is one constant for the model, known from the stream header.
    // Its size comes from the WakeCost policy (0: nothing is reserved).
    static long RES = -1, resExceeded = 0, resExceededMax = 0;
    /** Full block of a leaf that uses perLeaf attributes (all of them if negative): every class, every cell; lists of many-valued attributes not included. */
    static long reserveFor(int perLeaf) {
        if (OBJ < 0) OBJ = moa.core.SizeOf.fullSizeOf(new LeafBlock());
        int n = 0, dn = 0, b = 0; for (int i = 0; i < NA; i++) if (!NOMINAL[i]) n++; else if (CARD[i] <= DENSE) dn += CARD[i]; else b++;
        if (perLeaf < 0 || perLeaf >= NA) return OBJ + arr(ref() * C) + (long) C * arr(8L * (1 + 4 * n + dn)) + (b > 0 ? 2 * arr(ref() * b * C) : 0);
        double f = (double) perLeaf / NA; long cells = Math.round(f * (4 * n + dn)); int lists = (int) Math.ceil(f * b);   // a random subset: its expected content
        return OBJ + arr(ref() * C) + arr(2L * perLeaf) + (ANYNOM ? arr(4L * perLeaf) : 0) + arr(4L * (perLeaf + 1)) + (long) C * arr(8L * (1 + cells)) + (lists > 0 ? 2 * arr(ref() * lists * C) : 0);
    }
    /** Bytes in lists of many-valued attributes (they grow with the values seen, so they cannot be reserved exactly). */
    long listsBytes() { long b = 0; if (this.bk != null) for (int i = 0; i < this.bk.length; i++) if (this.bk[i] != null) b += arr(4L * this.bk[i].length) + arr(8L * this.bv[i].length); return b; }
    /** First split check after waking: the mark goes, and the unused part of the reservation is returned (its size). */
    long endWoken() { long back = bytes() - actual(); this.woken = false; return back; }

    // ---- exact sizes ----
    static long arr(long bytes) { return (16 + bytes + 7) / 8 * 8; }
    int len(boolean ow) { return 1 + (ow ? 5 : 4) * this.nNum + this.nDense; }
    /** What the ledger holds for this block: its real size, or its reservation while that is larger. */
    long bytes() { if (this == EMPTY) return 0; if (this == EMPTY_WOKEN) return RES; long a = actual(); return this.woken ? Math.max(a, RES) : a; }
    long actual() {
        if (this == EMPTY || this == EMPTY_WOKEN) return 0; if (this.att == null) return OBJ; long b = OBJ + arr(ref() * C);
        if (this.att != ALL) b += arr(2L * this.att.length) + (this.off == null ? 0 : arr(4L * this.off.length)) + listBytes;
        for (double[] d : this.num) if (d != null) b += arr(8L * d.length);
        if (this.bk != null) { b += 2 * arr(ref() * this.bk.length); for (int i = 0; i < this.bk.length; i++) if (this.bk[i] != null) b += arr(4L * this.bk[i].length) + arr(8L * this.bv[i].length); }
        return b;
    }
    void grow(long d) {
        if (this.woken) { long a = actual(); if (RES > 0 && a + d > RES) { resExceeded++; resExceededMax = Math.max(resExceededMax, a + d - RES); } d = Math.max(a + d, RES) - Math.max(a, RES); }   // inside the reservation nothing more is charged
        if (d > 0) { if (this == learning) tree.statsGrow(d); else lostGrowth += d; } }

    private void register() {
        short[] a = pending; boolean shared = a == ALL; int[] o = shared ? ALLOFF : offsets(a); int n = 0, dn = 0, b = 0;
        for (short i : a) if (!NOMINAL[i]) n++; else if (CARD[i] <= DENSE) dn += CARD[i]; else b++;
        long d = arr(ref() * C) + (shared ? 0 : arr(2L * a.length) + (o == null ? 0 : arr(4L * o.length)) + listBytes) + (b > 0 ? 2 * arr(ref() * b * C) : 0);
        grow(d); this.off = o; this.nNum = n; this.nDense = dn; this.own = pendingOwn; this.num = new double[C][]; if (b > 0) { this.bk = new int[b * C][]; this.bv = new double[b * C][]; } this.att = a;
    }
    double[] chunk(int c) {
        double[] d = this.num[c]; if (d != null) return d; int n = len(this.own); grow(arr(8L * n));
        d = new double[n]; for (int s = 0; s < this.nNum; s++) d[1 + 4 * s + 2] = Double.NaN; return this.num[c] = d;
    }
    /** First missing numeric value in this leaf: from now on every numeric attribute keeps its own weight (all equal until now). */
    void toOwn() {
        for (int c = 0; c < C; c++) if (this.num[c] != null) { grow(arr(8L * len(true)) - arr(8L * len(false))); double[] o = this.num[c], d = Arrays.copyOf(o, len(true)); int w = 1 + 4 * this.nNum + this.nDense; for (int s = 0; s < this.nNum; s++) d[w + s] = Double.isNaN(o[1 + 4 * s + 2]) ? 0 : o[0]; this.num[c] = d; }
        this.own = true;
    }
    /** Adds the record's weight to its class once, however many attributes report it. */
    double[] count(int c, double w) { double[] d = chunk(c); if (counted != stamp) { counted = stamp; before = d[0]; d[0] += w; } return d; }

    // ---- MOA's list interface ----
    int pos(int i) { if (this.att == ALL) return i < NA ? i : -1; return Arrays.binarySearch(this.att, (short) i); }
    @Override public int size() { return this.att == null ? 0 : this.att[this.att.length - 1] + 1; }
    @Override public AttributeClassObserver get(int i) {
        if (this.att == null) return null; int p = pos(i); if (p < 0) return null;
        int o = this.off == null ? p : this.off[p]; return NOMINAL[i] ? NOM.at(this, i, o) : NUM.at(this, o);
    }
    @Override public AttributeClassObserver set(int i, AttributeClassObserver x) { if (this.att == null) register(); get(i); return null; }

    // ---- readers ----
    static final class NumCursor extends StoredNumericObserver {
        private static final long serialVersionUID = 1L; LeafBlock b; int s;
        NumCursor at(LeafBlock b, int s) { this.b = b; this.s = s; this.classSlots = C; return this; }
        int w() { return 1 + 4 * this.b.nNum + this.b.nDense + this.s; }
        @Override boolean has(int c) { return c < C && this.b.num[c] != null && !Double.isNaN(this.b.num[c][3 + 4 * this.s]); }
        @Override Est est(int c) { double[] d = this.b.num[c]; return SCRATCH.set(this.b.own ? d[w()] : d[0], d[1 + 4 * this.s], d[2 + 4 * this.s]); }
        @Override double min(int c) { return this.b.num[c][3 + 4 * this.s]; }
        @Override double max(int c) { return this.b.num[c][4 + 4 * this.s]; }
        @Override public void observeAttributeClass(double v, int c, double w) {
            if (Double.isNaN(v)) return; double[] d = this.b.count(c, w); int k = 1 + 4 * this.s; Est e;
            if (Double.isNaN(d[k + 2])) { e = SCRATCH.set(0, 0, 0); d[k + 2] = v; d[k + 3] = v; }
            else { e = SCRATCH.set(this.b.own ? d[w()] : before, d[k], d[k + 1]); if (v < d[k + 2]) d[k + 2] = v; if (v > d[k + 3]) d[k + 3] = v; }
            e.addObservation(v, w); d[k] = e.getMean(); d[k + 1] = e.vs(); if (this.b.own) d[w()] = e.getTotalWeightObserved();
        }
    }
    static final class NomCursor extends StoredNominalObserver {
        private static final long serialVersionUID = 1L; LeafBlock b; int o, card; double[][] k;
        NomCursor at(LeafBlock b, int a, int o) { this.b = b; this.o = o; this.card = CARD[a]; this.k = null; return this; }
        boolean dense() { return this.card <= DENSE; }
        int base() { return 1 + 4 * this.b.nNum + this.o; }
        /** Counts per class as MOA holds them: as long as the largest value seen, null for a class not seen. */
        double[][] load() {
            if (this.k != null) return this.k; double[][] r = new double[C][]; int top = 0;
            for (int c = 0; c < C; c++) { if (dense()) { double[] d = this.b.num[c]; if (d == null) continue; int n = this.card; while (n > 0 && d[base() + n - 1] == 0) n--; if (n > 0) r[c] = Arrays.copyOfRange(d, base(), base() + n); }
                else { int[] q = this.b.bk[this.o * C + c]; if (q == null) continue; double[] v = this.b.bv[this.o * C + c]; r[c] = new double[q[q[0]] + 1]; for (int j = 1; j <= q[0]; j++) r[c][q[j]] = v[j]; }
                if (r[c] != null) top = c + 1; }
            return this.k = Arrays.copyOf(r, top);
        }
        @Override double[][] scratchCounts() { return load(); }
        @Override public int getMaxAttValsObserved() { int m = 0; for (double[] d : load()) if (d != null && d.length > m) m = d.length; return m; }
        @Override public double[][] getClassDistsResultingFromMultiwaySplit(int n) {
            moa.core.DoubleVector[] r = new moa.core.DoubleVector[n]; for (int i = 0; i < n; i++) r[i] = new moa.core.DoubleVector(); double[][] q = load();
            for (int c = 0; c < q.length; c++) if (q[c] != null) for (int j = 0; j < q[c].length; j++) r[j].addToValue(c, q[c][j]);
            double[][] d = new double[n][]; for (int i = 0; i < n; i++) d[i] = r[i].getArrayRef(); return d;
        }
        @Override public double probabilityOfAttributeValueGivenClass(double attVal, int c) {
            if (c >= C) return 0; int v = (int) attVal;
            if (dense()) { double[] d = this.b.num[c]; if (d == null) return 0; int n = 0, s = base(); double sum = 0; for (int j = 0; j < this.card; j++) { double x = d[s + j]; if (x != 0) { n = j + 1; sum += x; } } return n == 0 ? 0 : ((v < n ? d[s + v] : 0) + 1.0) / (sum + n); }
            int[] q = this.b.bk[this.o * C + c]; if (q == null) return 0; double[] x = this.b.bv[this.o * C + c]; int j = Arrays.binarySearch(q, 1, q[0] + 1, v); return ((j > 0 ? x[j] : 0) + 1.0) / (x[0] + q[q[0]] + 1);
        }
        @Override public void observeAttributeClass(double attVal, int c, double w) {
            if (Double.isNaN(attVal) || w == 0) return; int v = (int) attVal; this.k = null;
            if (v < 0 || (dense() && v >= this.card)) throw new IllegalArgumentException("nominal value index " + v + " is outside the " + this.card + " values declared for this attribute in the stream header");
            if (dense()) { this.b.count(c, w)[base() + v] += w; return; }
            int i = this.o * C + c; int[] q = this.b.bk[i]; double[] x = this.b.bv[i];
            if (q == null) { this.b.grow(arr(4L * 3) + arr(8L * 3)); q = this.b.bk[i] = new int[3]; x = this.b.bv[i] = new double[3]; }   // [number of values | values], [total | counts]
            int n = q[0], j = Arrays.binarySearch(q, 1, n + 1, v);
            if (j < 0) { j = -j - 1;
                if (n + 1 == q.length) { int m = n + 1 + Math.max(2, n / 4); this.b.grow(arr(4L * m) + arr(8L * m) - arr(4L * q.length) - arr(8L * x.length)); q = this.b.bk[i] = Arrays.copyOf(q, m); x = this.b.bv[i] = Arrays.copyOf(x, m); }
                System.arraycopy(q, j, q, j + 1, n + 1 - j); System.arraycopy(x, j, x, j + 1, n + 1 - j); q[j] = v; x[j] = 0; q[0] = n + 1; }
            x[j] += w; x[0] += w;
        }
    }
}
