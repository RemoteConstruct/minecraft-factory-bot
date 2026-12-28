package factorybot.core;

/** What the bot wants its hands to do this tick. Cleared every tick, so nothing can stay stuck down. */
public final class Out {
    public boolean fwd, back, left, right, jump, sneak, sprint;
    public boolean attackHold, useHold, attackTap, useTap;
    public boolean look, urgent, precise, follow, planned;
    public double yaw, pitch;

    public void clear() {
        fwd = back = left = right = jump = sneak = sprint = attackHold = useHold = attackTap = useTap = look = urgent = precise = follow = planned = false;
    }
    boolean moves() { return fwd || back || left || right; }
    public void still() { fwd = back = left = right = jump = sprint = false; }

    public void lookAt(Avatar a, double x, double y, double z) {
        double dx = x - a.x(), dy = y - a.eyeY(), dz = z - a.z(), h = Math.hypot(dx, dz);
        look = true;
        // straight up or down: keep the current heading instead of spinning
        double to = Math.toDegrees(Math.atan2(-dx, dz));
        if (h < 0.35 && Math.abs(dy) > Math.max(0.25, h * 1.2) && (h < 0.2 || Math.abs(Head.wrap(to - a.yaw())) < 12)) {
            yaw = a.yaw();
            h = Math.max(0, h * Math.cos(Math.toRadians(Head.wrap(to - yaw))));
        } else yaw = to;
        pitch = -Math.toDegrees(Math.atan2(dy, h));
    }
    /** Press the movement keys that go closest to a world direction, whatever way the head faces. */
    public void move(Avatar a, double dx, double dz) {
        if (Math.hypot(dx, dz) < 1e-4) return;
        double want = Math.toDegrees(Math.atan2(-dx, dz)), d = Head.wrap(want - a.yaw());
        int o = (int) Math.round(d / 45);
        fwd = o >= -1 && o <= 1;
        back = Math.abs(o) >= 3;
        right = o >= 1 && o <= 3;
        left = o <= -1 && o >= -3;
    }
}
