package factorybot.core;
import java.net.URI;
import java.nio.file.Path;
/** Lets a test point the API client at a local server; the real one has a fixed address. */
public final class OracleFor {
    public static boolean level(Brain b, int[] r) { b.push(new Flatten(b, r), "test"); return true; }
    public final Oracle o;
    public OracleFor(Config c, Path key, Path usage, URI u) { o = new Oracle(c, key, usage, u); }
    /** Pretend this is the way it came down. */
    public static void came(Brain b, java.util.List<Long> way) { b.crumbs.clear(); b.crumbs.addAll(way); b.skyPos = way.get(0); }
    /** The same wet block put back and dug out three times. */
    public static boolean churn(Brain b, long p) { b.flooded = null; for (int i = 0; i < 3; i++) b.churned(p); return b.flooded != null; }
    public static boolean due(Brain b) { return Haul.due(b); }
    public static void haul(Brain b) { if (!Haul.due(b)) throw new AssertionError("not due"); b.push(new Haul(b), "test"); b.run = Brain.Run.RUNNING; }
    public static Oracle.Reply read(String j, java.util.List<String> l) { return Oracle.read(j, l); }
}
