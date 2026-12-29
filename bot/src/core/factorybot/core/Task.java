package factorybot.core;

/** One job. Jobs can push smaller jobs on top of themselves and be interrupted at any tick. */
public abstract class Task {
    public enum R { RUN, DONE, FAIL }
    protected final Brain b;
    public final String name;
    /** Set for jobs ordered through the link or chat, so the result can be reported. */
    public String orderId;
    /** Why it was started, shown in state.json. */
    public String because = "";
    /** What happened, or what it is doing now. */
    public String note = "";
    public double[] target;
    public final long startTick;
    /** Tick after which this job is called off, whatever it is doing. */
    public long deadline = Long.MAX_VALUE;
    /** Ticks spent on this job itself, not on what it started. */
    int active;
    /** Slipped in between by the survival part, not asked for by the job below it: that one must not take it for its own. */
    boolean side;
    /** Not even started, and why: this has come to nothing too often. */
    String refused;
    /** Seen by whatever this job has started, it takes over again. */
    java.util.function.LongPredicate watch;
    Task within(int seconds) { deadline = b.tick + seconds * 20L; return this; }

    /** The world it was started in. A walk, a hole, a look round belong to one world: carried on in another they lead anywhere. */
    final String born;
    private static final java.util.Set<String> LOCAL = java.util.Set.of("goto", "gather", "stairs", "mine", "place", "collect", "explore", "look_around", "look_at", "survey", "cover", "catch_blaze", "descend", "way_back", "way_down", "hunt", "into_cave", "surface", "rise", "break_out", "pokes", "bore", "visit", "withdraw", "deposit", "shelter", "perch", "steps_down", "torch", "sail", "pour", "use", "forage", "loot");
    boolean lost() { return LOCAL.contains(name) && b.me != null && !born.isEmpty() && !born.equals(b.me.dimension()); }

    protected Task(Brain b, String name) { this.b = b; this.name = name; this.startTick = b.tick; born = b.me == null ? "" : b.me.dimension(); }
    public abstract R tick(Out out);
    /** Something else took over: let go of anything held open. */
    public void pause() {}
    public void childDone(Task child, boolean ok) {}
    /** What this one is after, in words that stay the same from one try to the next. */
    String wish() { return ""; }
    /** Standing still is part of the job right now: a furnace, a machine, the night. */
    public boolean patient() { return false; }
    protected R done(String n) { note = n; return R.DONE; }
    protected R fail(String n) { note = n; return R.FAIL; }
    protected void at(double x, double y, double z) { target = new double[] {x, y, z}; }
    protected void at(long p) { at(P.x(p) + 0.5, P.y(p) + 0.5, P.z(p) + 0.5); }
    public String describe() { return name + (note.isEmpty() ? "" : ": " + note); }
}
