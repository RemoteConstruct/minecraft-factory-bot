package factorybot.core;

import com.google.gson.*;
import java.io.*;
import java.nio.channels.SeekableByteChannel;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.*;

/** Link through files in one folder. All disk work happens on its own thread, about once a second. */
public final class FileLink implements Link, AutoCloseable {
    private static final Gson PRETTY = new GsonBuilder().setPrettyPrinting().create();
    private static final int MAX_READ = 1 << 20, MAX_LOG = 4 << 20;
    private final Path dir;
    private final ScheduledExecutorService io = Executors.newSingleThreadScheduledExecutor(r -> { Thread t = new Thread(r, "factorybot-link"); t.setDaemon(true); return t; });
    private final Queue<String> in = new ConcurrentLinkedQueue<>(), events = new ConcurrentLinkedQueue<>(), results = new ConcurrentLinkedQueue<>(), diary = new ConcurrentLinkedQueue<>();
    private final ConcurrentHashMap<String, JsonObject> files = new ConcurrentHashMap<>();
    private volatile String answer;
    private String lastAnswer = "";
    private long offset = -1;
    private byte[] partial = new byte[0];
    public volatile String problem = "";

    public Path folder() { return dir; }
    public FileLink(Path dir) { this(dir, 1000); }
    FileLink(Path dir, long period) {
        this.dir = dir;
        io.scheduleWithFixedDelay(this::cycle, 0, period, TimeUnit.MILLISECONDS);
    }

    public void state(JsonObject s) { files.put("state.json", s); }
    public void chests(JsonObject c) { files.put("chests.json", c); }
    public void question(JsonObject q) { files.put("question.json", q); }
    public void diary(String s) { if (diary.size() < 2000) diary.add(java.time.LocalDateTime.now().format(java.time.format.DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm")) + "  " + s.replaceAll("[\\r\\n]+", " ")); }
    private final java.util.Queue<String> jobs = new java.util.concurrent.ConcurrentLinkedQueue<>();
    public void jobs(String s) { if (jobs.size() < 500) jobs.add(s.stripTrailing()); }
    public void event(JsonObject e) { if (events.size() < 2000) events.add(e.toString()); }
    public void result(JsonObject r) { if (results.size() < 2000) results.add(r.toString()); }
    public List<String> orders() { List<String> l = new ArrayList<>(); String s; while ((s = in.poll()) != null) l.add(s); return l; }
    public String answer() { String a = answer; answer = null; return a; }

    private void cycle() {
        try {
            Files.createDirectories(dir);
            for (String k : new ArrayList<>(files.keySet())) { JsonObject o = files.remove(k); if (o != null) replace(dir.resolve(k), PRETTY.toJson(o)); }
            append(dir.resolve("events.jsonl"), events);
            append(dir.resolve("results.jsonl"), results);
            append(dir.resolve("diary.txt"), diary);
            Path j = dir.resolve("jobs.jsonl"); if (Files.exists(j) && Files.size(j) > 20_000_000) Files.move(j, dir.resolve("jobs-old.jsonl"), java.nio.file.StandardCopyOption.REPLACE_EXISTING);
            append(j, jobs);
            readOrders(dir.resolve("commands.jsonl"));
            readAnswer(dir.resolve("answer.json"));
            problem = "";
        } catch (Throwable e) { problem = e.toString(); }
    }
    private static void replace(Path f, String s) throws IOException {
        Path t = f.resolveSibling(f.getFileName() + ".tmp");
        Files.writeString(t, s);
        try { Files.move(t, f, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE); }
        catch (IOException e) { Files.move(t, f, StandardCopyOption.REPLACE_EXISTING); }
    }
    private static void append(Path f, Queue<String> q) throws IOException {
        if (q.isEmpty()) return;
        if (Files.exists(f) && Files.size(f) > MAX_LOG) Files.move(f, f.resolveSibling(f.getFileName() + ".old"), StandardCopyOption.REPLACE_EXISTING);
        StringBuilder b = new StringBuilder();
        List<String> taken = new ArrayList<>();
        String s;
        while ((s = q.poll()) != null) { taken.add(s); b.append(s).append('\n'); }
        try { Files.writeString(f, b, StandardOpenOption.CREATE, StandardOpenOption.APPEND); }
        catch (IOException e) { q.addAll(taken); throw e; }
    }
    /** Follows the file like tail. Orders written before the game started are old news and are skipped. */
    private void readOrders(Path f) throws IOException {
        long size = Files.isRegularFile(f) ? Files.size(f) : 0;
        if (offset < 0) { offset = size; if (size > 0) in.add("#skipped"); return; }
        if (size < offset) { offset = 0; partial = new byte[0]; } // file was started again
        if (size == offset) return;
        int n = (int) Math.min(MAX_READ, size - offset);
        ByteBuffer b = ByteBuffer.allocate(n);
        try (SeekableByteChannel c = Files.newByteChannel(f)) { c.position(offset); while (b.hasRemaining() && c.read(b) >= 0) { } }
        offset += b.position();
        byte[] all = Arrays.copyOf(partial, partial.length + b.position());
        System.arraycopy(b.array(), 0, all, partial.length, b.position());
        int from = 0;
        for (int i = 0; i < all.length; i++) if (all[i] == '\n') {
            String l = new String(all, from, i - from, StandardCharsets.UTF_8).trim();
            if (l.startsWith("\uFEFF")) l = l.substring(1);
            if (!l.isEmpty() && in.size() < 200) in.add(l);
            from = i + 1;
        }
        partial = all.length - from > 65536 ? new byte[0] : Arrays.copyOfRange(all, from, all.length);
    }
    private void readAnswer(Path f) throws IOException {
        if (!Files.isRegularFile(f) || Files.size(f) > 65536) return;
        String s = Files.readString(f);
        if (s.equals(lastAnswer)) return;
        // caught in the middle of being written: leave it and look again next time round
        try { if (!JsonParser.parseString(s).isJsonObject()) return; } catch (RuntimeException e) { return; }
        lastAnswer = s;
        answer = s;
    }
    /** Writes what is waiting, then stops. */
    public void close() {
        io.execute(this::cycle);
        io.shutdown();
        try { io.awaitTermination(2, TimeUnit.SECONDS); } catch (InterruptedException e) { Thread.currentThread().interrupt(); }
    }
}
