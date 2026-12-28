package factorybot.core;

import java.io.*;
import java.util.*;
import java.util.zip.GZIPInputStream;

/** Just enough NBT to read a structure file. Compounds become maps, lists become lists. */
final class Nbt {
    private static final int MAX_DEPTH = 64, MAX_ITEMS = 8_000_000;
    private int left = MAX_ITEMS;
    private Nbt() {}
    @SuppressWarnings("unchecked")
    static Map<String, Object> read(byte[] file) throws IOException {
        boolean gz = file.length > 2 && (file[0] & 255) == 0x1f && (file[1] & 255) == 0x8b;
        InputStream s = new ByteArrayInputStream(file);
        try (DataInputStream in = new DataInputStream(new BufferedInputStream(gz ? new GZIPInputStream(s) : s))) {
            if (in.readByte() != 10) throw new IOException("not a structure file");
            in.readUTF();
            return (Map<String, Object>) new Nbt().value(in, 10, 0);
        }
    }
    private Object value(DataInputStream in, int t, int depth) throws IOException {
        if (depth > MAX_DEPTH || --left < 0) throw new IOException("structure file is too deep or too big");
        switch (t) {
            case 1: return in.readByte(); case 2: return in.readShort(); case 3: return in.readInt(); case 4: return in.readLong();
            case 5: return in.readFloat(); case 6: return in.readDouble(); case 8: return in.readUTF();
            case 7: { int n = size(in); byte[] b = new byte[n]; in.readFully(b); return b; }
            case 11: { int n = size(in); int[] a = new int[n]; for (int i = 0; i < n; i++) a[i] = in.readInt(); return a; }
            case 12: { int n = size(in); long[] a = new long[n]; for (int i = 0; i < n; i++) a[i] = in.readLong(); return a; }
            case 9: { int e = in.readByte(), n = size(in); List<Object> l = new ArrayList<>(Math.min(n, 1 << 16)); for (int i = 0; i < n; i++) l.add(value(in, e, depth + 1)); return l; }
            case 10: { Map<String, Object> m = new LinkedHashMap<>(); for (int k; (k = in.readByte()) != 0; ) { String key = in.readUTF(); m.put(key, value(in, k, depth + 1)); } return m; }
            default: throw new IOException("bad structure file (tag " + t + ")");
        }
    }
    private int size(DataInputStream in) throws IOException { int n = in.readInt(); if (n < 0) return 0; if (n > MAX_ITEMS) throw new IOException("structure file is too big"); return n; }
}
