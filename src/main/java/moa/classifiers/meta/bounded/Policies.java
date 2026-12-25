package moa.classifiers.meta.bounded;

/** The policies given to the base, one per slot. A policy only chooses; the base keeps the budget whatever is chosen. */
public final class Policies {
    public final WakeCost wakeCost; public final WakeAdmission admission; public final FreezeRank freezeRank; public final WokenProtection protection; public final Levels levels; public final WakeTrigger trigger;
    public Policies(WakeCost wakeCost, WakeAdmission admission, FreezeRank freezeRank, WokenProtection protection, Levels levels) { this(wakeCost, admission, freezeRank, protection, levels, new WakeWhenRoom()); }
    public Policies(WakeCost wakeCost, WakeAdmission admission, FreezeRank freezeRank, WokenProtection protection, Levels levels, WakeTrigger trigger) {
        if (trigger == null || wakeCost == null || admission == null || freezeRank == null || protection == null || levels == null) throw new IllegalArgumentException("every slot needs a policy");
        if (!(levels.low() > 0 && levels.low() <= levels.high() && levels.high() <= 1)) throw new IllegalArgumentException("levels must satisfy 0 < low <= high <= 1");
        this.wakeCost = wakeCost; this.admission = admission; this.freezeRank = freezeRank; this.protection = protection; this.levels = levels; this.trigger = trigger;
    }
    /** The standard set. A new set for every model: policies may keep state. */
    public static Policies standard() { return new Policies(new FullBlockWakeCost(), new AdmitAll(), new LeastUsefulFirst(), new ProtectForGracePeriod(), new FixedLevels(), new WakeWhenRoom()); }
    /** From class names separated by commas (for the command line). Each goes to the slot whose interface it implements; the other slots keep the standard policy. */
    public static Policies named(String names) {
        Policies s = standard(); WakeCost c = s.wakeCost; WakeAdmission a = s.admission; FreezeRank r = s.freezeRank; WokenProtection p = s.protection; Levels l = s.levels; WakeTrigger g = s.trigger;
        if (names != null) for (String raw : names.split(",")) {
            String n = raw.trim(); if (n.isEmpty()) continue; Object o;
            try { o = Class.forName(n.indexOf('.') < 0 ? Policies.class.getPackage().getName() + "." + n : n).getDeclaredConstructor().newInstance(); }
            catch (Exception e) { throw new IllegalArgumentException("cannot create policy " + n, e); }
            boolean used = false;
            if (o instanceof WakeCost) { c = (WakeCost) o; used = true; } if (o instanceof WakeAdmission) { a = (WakeAdmission) o; used = true; } if (o instanceof FreezeRank) { r = (FreezeRank) o; used = true; }
            if (o instanceof WokenProtection) { p = (WokenProtection) o; used = true; } if (o instanceof Levels) { l = (Levels) o; used = true; } if (o instanceof WakeTrigger) { g = (WakeTrigger) o; used = true; }
            if (!used) throw new IllegalArgumentException(n + " is not a policy");
        }
        return new Policies(c, a, r, p, l, g);
    }
    @Override public String toString() { return this.wakeCost.getClass().getSimpleName() + "+" + this.admission.getClass().getSimpleName() + "+" + this.freezeRank.getClass().getSimpleName() + "+" + this.protection.getClass().getSimpleName() + "+" + this.levels.getClass().getSimpleName() + "+" + this.trigger.getClass().getSimpleName(); }
}
