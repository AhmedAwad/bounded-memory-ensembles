package moa.tasks;

import com.yahoo.labs.samoa.instances.*;
import moa.classifiers.AbstractClassifier;
import moa.classifiers.Classifier;
import moa.classifiers.meta.*;
import moa.classifiers.meta.bounded.BoundedEnsemble;
import moa.classifiers.meta.bounded.LedgerProbe;
import moa.classifiers.meta.bounded.StatStore;
import moa.classifiers.meta.bounded.StoredHoeffdingTree;
import moa.classifiers.meta.imbalanced.onlinebagging.OOB;
import moa.classifiers.meta.imbalanced.onlinebagging.UOB;
import moa.classifiers.trees.*;
import moa.core.*;
import moa.streams.ArffFileStream;
import java.io.*;
import java.lang.reflect.*;
import java.util.*;

/**
 * Experiment runner of the study: one configuration per JVM, test-then-train on a binary ARFF stream, no label delay.
 * The model is measured (SizeOf of the whole model) every --every instances, outside the timed learning.
 *
 * Arguments (--key value):
 *   --data FILE --out CSV --name TAG --method ARF|OOB|UOB|HT --rule RULE --trees N --seed S [--limit N] [--every N] [--votes FILE]
 * Rules (budgets in kB = 1,000 bytes):
 *   MOA              stock MOA learner (reference)
 *   Bound&lt;kB&gt;       ours: BoundedEnsemble, whole-model budget checked before each commitment
 *   Stored&lt;MB&gt;      ours without the bound: stored trees only (identity check against stock MOA)
 *   MoaLim&lt;kB&gt;      rival: MOA's own per-tree limit (-m budget/trees, size check every 100 instances)
 *   Cap&lt;kB&gt;         rival: stock learner + whole-model size check every 100 instances, freezing least promising leaves
 *   Fewer&lt;kB&gt;       rival: stock learner with fewer trees (--trees), audited against the budget
 *   (FewBound = rule Bound&lt;kB&gt; with fewer trees.)
 * Output: per-check CSV (--out); on stdout RESULT (recall, G-mean, AUC, accuracy, peak, learn time), BOUNDAUDIT (true size
 * vs budget), and for ours STORE, CAUSES, OVER and ledger lines. System properties: bme.freeze=forest|tree|none (ablations),
 * bme.noDetectorCharge=true (old shell accounting), bme.gapdiag=true (GAP lines: true vs ledger size per check).
 * Run with -javaagent:sizeofag-1.0.4.jar (MOA's SizeOf).
 */
public class RunnerBoundedMemory {
    static Field f(Class<?> c, String n) throws Exception { Field x = c.getDeclaredField(n); x.setAccessible(true); return x; }

    static final boolean GAPDIAG = Boolean.getBoolean("bme.gapdiag");
    static long auditBudget = 0;   // rivals (MoaLim, Cap, Fewer): budget the true size is audited against
    static long capBytes = 0;      // rule Cap
    static StatStore stat;         // rules Bound / Stored
    static long auditN = 0, auditOver = 0, auditMaxGap = Long.MIN_VALUE, auditMinGap = Long.MAX_VALUE; static double auditMaxRatio = 0;

    public static void main(String[] a) throws Exception {
        Map<String,String> o = new HashMap<>(); for (int i = 0; i + 1 < a.length; i += 2) o.put(a[i].substring(2), a[i+1]);
        String name = o.get("name"), method = o.get("method"), rule = o.get("rule"); int trees = Integer.parseInt(o.get("trees")), seed = Integer.parseInt(o.get("seed"));
        int limit = Integer.parseInt(o.getOrDefault("limit", "1000000000")), every = Integer.parseInt(o.getOrDefault("every", "5000"));

        ArffFileStream s = new ArffFileStream(o.get("data"), -1); s.prepareForUse();
        List<Instance> D = new ArrayList<>(); int[] cnt = new int[2];
        while (s.hasMoreInstances() && D.size() < limit) { Instance x = s.nextInstance().getData(); D.add(x); cnt[(int) x.classValue()]++; }
        int mino = cnt[0] < cnt[1] ? 0 : 1;
        Instances ds = new Instances(s.getHeader(), 0); ds.setClassIndex(s.getHeader().classIndex());

        AbstractClassifier c = make(method, rule, trees, seed);              // the learner whose size is audited
        Classifier learner = stat != null ? new BoundedEnsemble(c, stat) : c;  // what is trained and asked for votes
        learner.setModelContext(new InstancesHeader(ds)); learner.prepareForUse();

        PrintWriter out = new PrintWriter(new FileWriter(o.get("out"))), votes = o.containsKey("votes") ? new PrintWriter(new BufferedWriter(new FileWriter(o.get("votes")))) : null;
        out.println("stream,method,rule,trees,seed,n,bytes,live_trees,decision_nodes,leaves,tp,fn,tn,fp,learn_ms,status");
        LeafCap cap = capBytes > 0 ? new LeafCap() : null;
        long[] k = new long[4]; float[] score = new float[D.size()]; long learn = 0, nan = 0, peak = 0, dn = 0, lf = 0;
        for (int i = 0; i < D.size(); i++) {
            Instance x = D.get(i).copy(); x.setDataset(ds); int y = (int) x.classValue(); long t0 = System.nanoTime();
            double[] v = learner.getVotesForInstance(x); int p = Utils.maxIndex(v);
            double vm = v.length > mino ? v[mino] : 0, sum = 0; for (double q : v) sum += q;
            float sc = sum > 0 ? (float) (vm / sum) : 0f; if (Float.isNaN(sc)) { nan++; sc = 0f; } score[i] = sc;
            if (y == mino) k[p == y ? 0 : 1]++; else k[p == y ? 2 : 3]++;
            if (votes != null) { StringBuilder b = new StringBuilder(); for (double q : v) b.append(Long.toHexString(Double.doubleToLongBits(q))).append(' '); votes.println(b); }
            learner.trainOnInstance(x); learn += System.nanoTime() - t0;   // ours: the store's per-instance tick runs inside, before the trees train
            int n = i + 1; boolean last = n == D.size();
            if (cap != null && n % 100 == 0) { long t1 = System.nanoTime(); peak = Math.max(peak, cap.enforce(c, live(c), capBytes)); learn += System.nanoTime() - t1; }
            if (n % every == 0 || last) {
                long b = SizeOf.fullSizeOf(c) + (stat != null ? stat.bytes() : 0); peak = Math.max(peak, b); dn = 0; lf = 0; List<HoeffdingTree> L = live(c);
                if (stat == null && auditBudget > 0) { auditN++; if (b > auditBudget) auditOver++; auditMaxRatio = Math.max(auditMaxRatio, (double) b / auditBudget); }
                if (stat != null && stat.bounded) { long led = stat.committed(); auditN++; if (b > stat.budget) auditOver++; auditMaxRatio = Math.max(auditMaxRatio, (double) b / stat.budget); auditMaxGap = Math.max(auditMaxGap, b - led); auditMinGap = Math.min(auditMinGap, b - led); }
                if (stat != null && stat.bounded && GAPDIAG) { long led = stat.committed(); long ts = stat.trueShellNow(); long st = stat.bytes(); System.out.printf(Locale.ROOT, "GAP,%d,true=%d,ledger=%d,true_shell=%d,ledger_shell=%d,true_nodes=%d,ledger_nodes=%d,store=%d,woken_rec=%d%n", n, b, led, ts, stat.ledgerShell(), b - st - ts, stat.ledgerNodes(), st, led - stat.ledgerShell() - stat.ledgerNodes() - st); }
                for (HoeffdingTree h : L) { dn += f(HoeffdingTree.class, "decisionNodeCount").getInt(h); lf += f(HoeffdingTree.class, "activeLeafNodeCount").getInt(h) + f(HoeffdingTree.class, "inactiveLeafNodeCount").getInt(h); }
                out.printf(Locale.ROOT, "%s,%s,%s,%d,%d,%d,%d,%d,%d,%d,%d,%d,%d,%d,%d,%s%n", name, method, rule, trees, seed, n, b, L.size(), dn, lf, k[0], k[1], k[2], k[3], learn / 1000000, last ? "FINISHED" : "running"); out.flush();
            }
        }
        out.close(); if (votes != null) votes.close();
        if (cap != null) System.out.println(cap.line());
        if (stat != null) System.out.println(stat.line());
        if (stat != null && stat.bounded) LedgerProbe.report(c, live(c), stat);
        if (stat != null && stat.bounded) System.out.println(stat.causesAndOver());
        if (stat == null && auditBudget > 0) System.out.printf(Locale.ROOT, "BOUNDAUDIT,checks=%d,true_over_budget=%d,max_true_over_budget=%.3f%n", auditN, auditOver, auditMaxRatio);
        if (stat != null && stat.bounded) System.out.printf(Locale.ROOT, "BOUNDAUDIT,checks=%d,true_over_budget=%d,max_true_over_budget=%.3f,max_true_minus_ledger=%d,min_true_minus_ledger=%d%n", auditN, auditOver, auditMaxRatio, auditMaxGap, auditMinGap);
        Integer[] ix = new Integer[score.length]; for (int i = 0; i < ix.length; i++) ix[i] = i; Arrays.sort(ix, (p, q) -> Float.compare(score[p], score[q]));
        double R = 0; long np = k[0] + k[1], nn = k[2] + k[3];
        for (int i = 0; i < ix.length; ) { int j = i; while (j < ix.length && score[ix[j]] == score[ix[i]]) j++; double r = (i + 1 + j) / 2.0; for (int z = i; z < j; z++) if ((int) D.get(ix[z]).classValue() == mino) R += r; i = j; }
        double rec = (double) k[0] / np, sp = (double) k[2] / nn;
        System.out.printf(Locale.ROOT, "RESULT,%s,%s,%s,%d,%d,n=%d,recall=%.4f,gmean=%.4f,auc=%.4f,acc=%.4f,peakMB=%.2f,splits=%d,leaves=%d,learn_s=%.1f,nan=%d%n", name, method, rule, trees, seed, D.size(), rec, Math.sqrt(rec * sp), (R - np * (np + 1) / 2.0) / ((double) np * nn), (double) (k[0] + k[2]) / D.size(), peak / 1e6, dn, lf, learn / 1e9, nan);
    }

    static AbstractClassifier stock(String method, int trees, int seed) {
        if (method.equals("ARF")) { AdaptiveRandomForest r = new AdaptiveRandomForest(); r.ensembleSizeOption.setValue(trees); r.setRandomSeed(seed); return r; }
        if (method.equals("OOB") || method.equals("UOB")) { OOB o = method.equals("UOB") ? new UOB() : new OOB(); o.ensembleSizeOption.setValue(trees); o.setRandomSeed(seed); o.randomSeedOption.setValue(seed); return o; }
        if (method.equals("HT")) return new HoeffdingTree();
        throw new IllegalArgumentException(method);
    }

    static AbstractClassifier make(String method, String rule, int trees, int seed) {
        if (rule.startsWith("Bound") || rule.startsWith("Stored")) {   // ours; the trees are swapped for stored trees by BoundedEnsemble
            boolean bd = rule.startsWith("Bound"); long v = Long.parseLong(rule.substring(bd ? 5 : 6));
            stat = bd ? new StatStore(v * 1000L, true) : new StatStore(v << 20);
            return method.equals("HT") ? new StoredHoeffdingTree() : stock(method, trees, seed);
        }
        if (rule.startsWith("Fewer")) { auditBudget = Long.parseLong(rule.substring(5)) * 1000L; return stock(method, trees, seed); }
        if (rule.startsWith("Cap")) { capBytes = Long.parseLong(rule.substring(3)) * 1000L; auditBudget = capBytes; return stock(method, trees, seed); }
        if (rule.startsWith("MoaLim")) {   // forest budget split evenly over the trees; size check every 100 (-e)
            long bud = Long.parseLong(rule.substring(6)) * 1000L; auditBudget = bud; int per = (int) Math.min(Integer.MAX_VALUE, method.equals("HT") ? bud : bud / trees);
            String lim = " -m " + per + " -e 100";
            AbstractClassifier c = stock(method, trees, seed);
            if (c instanceof AdaptiveRandomForest) { AdaptiveRandomForest r = (AdaptiveRandomForest) c; r.treeLearnerOption.setValueViaCLIString(r.treeLearnerOption.getValueAsCLIString().replaceAll(" -e \\d+", "") + lim); }
            else if (c instanceof OOB) ((OOB) c).baseLearnerOption.setValueViaCLIString("trees.HoeffdingTree" + lim);
            else c.getOptions().setViaCLIString(lim.trim());
            return c;
        }
        if (rule.equals("MOA")) return stock(method, trees, seed);
        throw new IllegalArgumentException("rule " + rule);
    }

    static List<HoeffdingTree> live(Classifier c) throws Exception {
        List<HoeffdingTree> L = new ArrayList<>();
        if (c instanceof HoeffdingTree) L.add((HoeffdingTree) c);
        else if (c instanceof OzaBag) { for (Object h : (Object[]) f(OzaBag.class, "ensemble").get(c)) L.add((HoeffdingTree) h); }
        else { Field fe = f(AdaptiveRandomForest.class, "ensemble"); Object e = fe.get(c); Class<?> M = fe.getType().getComponentType(); Field ft = f(M, "classifier"), fb = f(M, "bkgLearner");
            for (int i = 0; e != null && i < Array.getLength(e); i++) { Object m = Array.get(e, i); L.add((HoeffdingTree) ft.get(m)); Object b = fb.get(m); if (b != null) L.add((HoeffdingTree) ft.get(b)); } }
        return L;
    }
}
