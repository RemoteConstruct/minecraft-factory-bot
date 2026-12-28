package factorybot.core;

/** Block position packed into a long: x 26 bits, z 26 bits, y 12 bits. */
public final class P {
    private P() {}
    public static long pack(int x, int y, int z) {
        return ((long) (x & 0x3FFFFFF) << 38) | ((long) (z & 0x3FFFFFF) << 12) | (y & 0xFFFL);
    }
    public static int x(long p) { return (int) (p >> 38); }
    public static int y(long p) { return (int) (p << 52 >> 52); }
    public static int z(long p) { return (int) (p << 26 >> 38); }
    public static long add(long p, int dx, int dy, int dz) { return pack(x(p) + dx, y(p) + dy, z(p) + dz); }
    public static int floor(double v) { int i = (int) v; return v < i ? i - 1 : i; }
    public static double dist(long p, double x, double y, double z) {
        double a = x(p) + 0.5 - x, b = y(p) + 0.5 - y, c = z(p) + 0.5 - z;
        return Math.sqrt(a * a + b * b + c * c);
    }
    public static String str(long p) { return x(p) + " " + y(p) + " " + z(p); }
}
