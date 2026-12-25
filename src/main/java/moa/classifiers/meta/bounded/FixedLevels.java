package moa.classifiers.meta.bounded;

/** Fixed levels: free down to 90% of the budget, wake up to 95%. */
public final class FixedLevels implements Levels {
    private final double low, high;
    public FixedLevels() { this(0.90, 0.95); }
    public FixedLevels(double low, double high) { this.low = low; this.high = high; }
    @Override public double low() { return this.low; }
    @Override public double high() { return this.high; }
}
