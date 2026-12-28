package factorybot.core;

import java.util.Collection;
import java.util.Locale;

/** Decides whether the bot may act at all. Singleplayer always; servers only when listed in the config. */
public final class SafetyGate {
    private SafetyGate() {}
    static String norm(String a) {
        String s = a == null ? "" : a.trim().toLowerCase(Locale.ROOT);
        if (s.endsWith(".")) s = s.substring(0, s.length() - 1);
        return s.endsWith(":25565") ? s.substring(0, s.length() - 6) : s;
    }
    /** Null when allowed, otherwise the reason to show. */
    public static String check(boolean inWorld, boolean singleplayer, String address, Collection<String> allowed) {
        if (!inWorld) return "not in a world";
        if (singleplayer) return null;
        for (String s : allowed) if (s != null && s.trim().equals("*")) return null; // the owner of this copy said: anywhere
        String a = norm(address);
        if (!a.isEmpty()) for (String s : allowed) if (norm(s).equals(a)) return null;
        return "this is a multiplayer server (" + (a.isEmpty() ? "unknown address" : a) + ") that is not in allowed_servers";
    }
}
