package moa.classifiers.meta.bounded;

import java.lang.reflect.Array;
import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.util.*;
import com.yahoo.labs.samoa.instances.*;
import moa.classifiers.AbstractClassifier;
import moa.classifiers.meta.AdaptiveRandomForest;
import moa.classifiers.trees.HoeffdingTree;
import moa.core.SizeOf;
import moa.streams.ArffFileStream;

/**
 * Diagnostic, not part of the build: checks the byte count PART BY PART against the objects that are really in memory.
 * Every object reachable from the learner is assigned to exactly one part; each part is compared with what the count holds for it,
 * leaf by leaf and tree by tree, so that an error in one part cannot hide behind slack in another. Anything it cannot assign is listed.
 * args: arff limit learner(ARF|OOB|UOB|HT) budgetBytes trees every
 */
public final class CountVerifier {
    static final IdentityHashMap<Object, Boolean> SEEN = new IdentityHashMap<>();
    static final Map<Class<?>, Field[]> FIELDS = new HashMap<>();
    static Field[] fields(Class<?> c) {
        Field[] f = FIELDS.get(c); if (f != null) return f; List<Field> L = new ArrayList<>();
        for (Class<?> k = c; k != null; k = k.getSuperclass()) for (Field x : k.getDeclaredFields()) { if (Modifier.isStatic(x.getModifiers()) || x.getType().isPrimitive()) continue; try { x.setAccessible(true); L.add(x); } catch (RuntimeException e) { throw new RuntimeException("cannot open " + k.getName() + "." + x.getName() + ": " + e); } }
        f = L.toArray(new Field[0]); FIELDS.put(c, f); return f;
    }
    /** Bytes of everything reachable from root that has not been seen before; stops at tree nodes, trees and blocks other than root. Classes found go to cls. */
    static long walk(Object root, Map<String, long[]> cls) throws Exception {
        long sum = 0; ArrayDeque<Object> st = new ArrayDeque<>(); st.push(root);
        while (!st.isEmpty()) { Object o = st.pop(); if (o == null || o instanceof Class || SEEN.put(o, true) != null) continue;
            long z = SizeOf.sizeOf(o); sum += z; if (cls != null) { long[] q = cls.computeIfAbsent(o.getClass().getName(), k -> new long[2]); q[0]++; q[1] += z; }
            Class<?> c = o.getClass();
            if (c.isArray()) { if (!c.getComponentType().isPrimitive()) for (int i = 0, n = Array.getLength(o); i < n; i++) { Object v = Array.get(o, i); if (v != null && !stop(v, root)) st.push(v); } }
            else for (Field f : fields(c)) { Object v = f.get(o); if (v != null && !stop(v, root)) st.push(v); } }
        return sum;
    }
    static boolean stop(Object v, Object root) { return v != root && (v instanceof HoeffdingTree.Node || v instanceof HoeffdingTree || v instanceof LeafBlock || v instanceof StatStore); }

    // worst case seen for each part: true bytes minus counted bytes (above zero = the count is too low)
    static final String[] PART = {"leaf (node and class counts)", "block of a leaf", "frozen leaf", "split nodes of a tree", "shared objects", "fixed part", "base's own memory", "whole model (with the base)"};
    static final long[] worst = new long[PART.length], viol = new long[PART.length], n = new long[PART.length]; static { Arrays.fill(worst, Long.MIN_VALUE); }
    static final Map<String, long[]> UNKNOWN = new TreeMap<>(); static long checks = 0, totalMismatchMax = 0;
    static long goneMax = 0, goneTreesAtMax = 0;
    /** True bytes of the nodes of trees that have a record but are no longer part of the learner (they were walked above, so they must be taken off the sum). */
    static long goneTrue(StatStore st, IdentityHashMap<Object, Boolean> live) throws Exception { long z = 0; IdentityHashMap<Object, Boolean> keep = new IdentityHashMap<>(SEEN);
        for (StatStore.TreeRec r : st.trees.values()) if (r.tree != null && !live.containsKey(r.tree) && r.tree.root() != null) { SEEN.clear(); for (Object s : new Object[]{LeafBlock.ALL, LeafBlock.ALLOFF, LeafBlock.EMPTY, LeafBlock.EMPTY_WOKEN}) if (s != null) SEEN.put(s, true);
            ArrayDeque<HoeffdingTree.Node> q = new ArrayDeque<>(); q.push((HoeffdingTree.Node) r.tree.root()); while (!q.isEmpty()) { HoeffdingTree.Node nd = q.pop(); z += walk(nd, null); if (nd instanceof HoeffdingTree.SplitNode) for (Object ch : StatStore.childList((HoeffdingTree.SplitNode) nd)) if (ch != null) q.push((HoeffdingTree.Node) ch);
                if (nd instanceof HoeffdingTree.ActiveLearningNode) { LeafBlock b = (LeafBlock) (Object) StoredHoeffdingTree.observers((HoeffdingTree.ActiveLearningNode) nd); if (b != LeafBlock.EMPTY && b != LeafBlock.EMPTY_WOKEN) z += walk(b, null); } } }
        SEEN.clear(); SEEN.putAll(keep); return z; }
    static void cmp(int part, long truth, long counted) { n[part]++; long d = truth - counted; if (d > worst[part]) worst[part] = d; if (d > 0) viol[part]++; }
    static void expect(Map<String, long[]> cls, String what, String... ok) { Set<String> S = new HashSet<>(Arrays.asList(ok)); for (Map.Entry<String, long[]> e : cls.entrySet()) if (!S.contains(e.getKey())) { long[] q = UNKNOWN.computeIfAbsent(what + " -> " + e.getKey(), k -> new long[2]); q[0] += e.getValue()[0]; q[1] += e.getValue()[1]; } }

    static void verify(AbstractClassifier model, StatStore st) throws Exception {
        checks++; SEEN.clear(); long treesTrue = 0, sharedTrue = 0;
        // shared objects first, so that no leaf is given them
        for (Object s : new Object[]{LeafBlock.ALL, LeafBlock.ALLOFF, LeafBlock.EMPTY, LeafBlock.EMPTY_WOKEN}) if (s != null) SEEN.put(s, true);
        // Java keeps ONE empty array for all empty lists of the program; a block is such a list, so every block points to it (16 B, once)
        Field ed = ArrayList.class.getDeclaredField("elementData"); ed.setAccessible(true); Object jdkEmpty = ed.get(LeafBlock.EMPTY); SEEN.put(jdkEmpty, true); boolean anyBlock = false;
        boolean anyAll = false, anyEmpty = false, anyWoken = false;
        for (StatStore.TreeRec r : st.trees.values()) { if (r.tree == null) continue; BoundedTree t = r.tree; long leaf0, inactive;
            if (t instanceof StoredARFTree) { leaf0 = StoredARFTree.LEAF0; inactive = StoredARFTree.INACTIVE; } else { leaf0 = StoredHoeffdingTree.LEAF0; inactive = StoredHoeffdingTree.INACTIVE; }
            long countedLeaves = 0, splitTrue = 0; ArrayDeque<HoeffdingTree.Node> q = new ArrayDeque<>(); if (t.root() != null) q.push((HoeffdingTree.Node) t.root());
            while (!q.isEmpty()) { HoeffdingTree.Node nd = q.pop(); Map<String, long[]> cls = new HashMap<>();
                if (nd instanceof HoeffdingTree.SplitNode) { splitTrue += walk(nd, cls); for (Object ch : StatStore.childList((HoeffdingTree.SplitNode) nd)) if (ch != null) q.push((HoeffdingTree.Node) ch);
                    for (Iterator<String> it = cls.keySet().iterator(); it.hasNext(); ) { String k = it.next(); if (k.equals(nd.getClass().getName()) || k.startsWith("moa.classifiers.core.conditionaltests.")) it.remove(); }
                    expect(cls, "split node", "moa.core.AutoExpandVector", "[Ljava.lang.Object;", "moa.core.DoubleVector", "[D"); }
                else if (nd instanceof HoeffdingTree.ActiveLearningNode) { HoeffdingTree.ActiveLearningNode a = (HoeffdingTree.ActiveLearningNode) nd; LeafBlock b = (LeafBlock) (Object) StoredHoeffdingTree.observers(a);
                    int[] list = a instanceof moa.classifiers.trees.ARFHoeffdingTree.RandomLearningNode ? (int[]) LeafBlock.LIST.get(a) : null; if (list != null) SEEN.put(list, true);   // the subset is counted with the block
                    long nodeTrue = walk(a, cls); cls.remove(a.getClass().getName()); expect(cls, "leaf", "moa.core.DoubleVector", "[D");
                    long blockTrue = list == null ? 0 : SizeOf.sizeOf(list);
                    if (b == LeafBlock.EMPTY) anyEmpty = true; else if (b == LeafBlock.EMPTY_WOKEN) anyWoken = true; else { anyBlock = true; if (ed.get(b) != jdkEmpty) throw new IllegalStateException("a block holds a list array of its own"); Map<String, long[]> bc = new HashMap<>(); blockTrue += walk(b, bc); bc.remove(LeafBlock.class.getName()); expect(bc, "block", "[S", "[I", "[D", "[[D", "[[I"); if (b.att == LeafBlock.ALL) anyAll = true; }
                    long counted = t instanceof StoredARFTree ? ((StoredARFTree) t).charged(a) : ((StoredHoeffdingTree) t).charged(a);
                    cmp(0, nodeTrue, leaf0); cmp(1, blockTrue, counted - leaf0); countedLeaves += counted; treesTrue += nodeTrue + blockTrue; }
                else { long z = walk(nd, cls); cls.remove(nd.getClass().getName()); expect(cls, "frozen leaf", "moa.core.DoubleVector", "[D"); long counted = nd instanceof FrozenLeaf ? ((FrozenLeaf) nd).bytes() : inactive; cmp(2, z, counted); countedLeaves += counted; treesTrue += z; } }
            cmp(3, splitTrue, r.bytes - countedLeaves); treesTrue += splitTrue; }
        // shared objects that are in use, against what the count holds for them
        if (anyAll) { sharedTrue += SizeOf.sizeOf(LeafBlock.ALL); if (LeafBlock.ALLOFF != null) sharedTrue += SizeOf.sizeOf(LeafBlock.ALLOFF); }
        if (anyBlock || anyEmpty || anyWoken) sharedTrue += SizeOf.sizeOf(jdkEmpty);
        if (anyEmpty) sharedTrue += SizeOf.sizeOf(LeafBlock.EMPTY); if (anyWoken) sharedTrue += SizeOf.sizeOf(LeafBlock.EMPTY_WOKEN);
        long fixedTrue = st.trueShellNow(), fixedCounted = st.shell + st.pendingShell + st.shellReserve - st.marginShared;
        cmp(4, sharedTrue, st.marginShared); cmp(5, fixedTrue, fixedCounted);
        long ownTrue = st.ownMemory(); cmp(6, ownTrue, st.ownCountedNow());
        long whole = SizeOf.fullSizeOf(model); cmp(7, whole + ownTrue, st.committed());
        // trees the learner no longer holds but that still have a record: counted, although their memory is free already
        IdentityHashMap<Object, Boolean> live = new IdentityHashMap<>(); { ArrayDeque<Object> q2 = new ArrayDeque<>(); IdentityHashMap<Object, Boolean> s2 = new IdentityHashMap<>(); q2.push(model);
            while (!q2.isEmpty()) { Object o = q2.pop(); if (o == null || o instanceof Class || o instanceof HoeffdingTree.Node || o instanceof StatStore || s2.put(o, true) != null) continue; if (o instanceof BoundedTree) live.put(o, true);
                Class<?> k = o.getClass(); if (k.isArray()) { if (!k.getComponentType().isPrimitive()) for (int i = 0, m = Array.getLength(o); i < m; i++) { Object x = Array.get(o, i); if (x != null) q2.push(x); } } else for (Field f : fields(k)) { Object x = f.get(o); if (x != null) q2.push(x); } } }
        long gone = 0, goneTrees = 0; for (StatStore.TreeRec r : st.trees.values()) if (r.tree != null && !live.containsKey(r.tree)) { gone += r.bytes; goneTrees++; }
        if (gone > goneMax) { goneMax = gone; goneTreesAtMax = goneTrees; }
        long mine = treesTrue + sharedTrue + fixedTrue - goneTrue(st, live); if (Math.abs(whole - mine) > totalMismatchMax) totalMismatchMax = Math.abs(whole - mine);
    }

    public static void main(String[] a) throws Exception {
        ArffFileStream s = new ArffFileStream(a[0], -1); s.prepareForUse(); int limit = Integer.parseInt(a[1]), trees = Integer.parseInt(a[4]), every = Integer.parseInt(a[5]); String m = a[2];
        AbstractClassifier c;
        if (m.equals("ARF")) { AdaptiveRandomForest r = new AdaptiveRandomForest(); r.ensembleSizeOption.setValue(trees); r.setRandomSeed(1009); c = r; }
        else if (m.equals("HT")) c = new StoredHoeffdingTree();
        else { moa.classifiers.meta.imbalanced.onlinebagging.OOB o = m.equals("UOB") ? new moa.classifiers.meta.imbalanced.onlinebagging.UOB() : new moa.classifiers.meta.imbalanced.onlinebagging.OOB(); o.ensembleSizeOption.setValue(trees); o.setRandomSeed(1009); o.randomSeedOption.setValue(1009); c = o; }
        StatStore st = new StatStore(Long.parseLong(a[3]), true); BoundedEnsemble b = new BoundedEnsemble(c, st); Instances ds = new Instances(s.getHeader(), 0); ds.setClassIndex(s.getHeader().classIndex());
        b.setModelContext(new InstancesHeader(ds)); b.prepareForUse(); int done = 0;
        for (int i = 1; i <= limit && s.hasMoreInstances(); i++) { b.trainOnInstance(s.nextInstance().getData()); done = i; if (i % every == 0 || i == 1 || i == 2 || i == 5 || i == 17 || i == 60) verify(c, st); }
        StringBuilder o = new StringBuilder("VERIFY," + new java.io.File(a[0]).getName().replace(".arff", "") + "," + m + ",budget=" + a[3] + ",records=" + done + ",checks=" + checks + ",policies=" + st.policies + ",frozen=" + st.frozen + ",woken=" + st.woken);
        boolean clean = UNKNOWN.isEmpty();
        for (int p = 0; p < PART.length; p++) { o.append("\n  ").append(String.format("%-30s compared %9d  count too low in %7d  worst true-minus-counted %9d B", PART[p], n[p], viol[p], n[p] == 0 ? 0 : worst[p])); if (viol[p] > 0 && p != 7) clean = false; }
        if (viol[7] > 0) clean = false; if (goneMax > 0 || LeafBlock.lostGrowth > 0 || st.lostCharges > 0) clean = false;
        o.append("\n  growth that could not be counted: ").append(LeafBlock.lostGrowth).append(" B; charges for a tree without a record: ").append(st.lostCharges);
        o.append("\n  my parts add up to the measured whole within ").append(totalMismatchMax).append(" B");
        o.append("\n  counted for trees the learner has dropped already (count too HIGH): at most ").append(goneMax).append(" B for ").append(goneTreesAtMax).append(" trees");
        for (Map.Entry<String, long[]> e : UNKNOWN.entrySet()) o.append("\n  NOT ASSIGNED: ").append(e.getKey()).append("  objects=").append(e.getValue()[0]).append(" bytes=").append(e.getValue()[1]);
        o.append("\n  RESULT ").append(clean ? "CLEAN" : "NOT CLEAN"); System.out.println(o);
    }
}
