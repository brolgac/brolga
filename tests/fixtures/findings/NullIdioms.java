// The 53 idioms of #1115. `null_safety::the_everyday_idioms_are_accepted_or_refused_as_listed`
// holds the list of what is accepted and refused, with the reason for each refusal.
import java.io.*;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import java.util.stream.*;
import org.jspecify.annotations.*;

@NullMarked
class NullIdioms {
    record User(String name, @Nullable String mail, @Nullable User boss) {}
    static final Map<String, String> CITIES = Map.of("Ada", "London");
    private final Map<String, List<String>> groups = new HashMap<>();
    private final Deque<String> queue = new ArrayDeque<>();
    private @Nullable String cache;
    private @Nullable User user;
    private static @Nullable NullIdioms instance;

    static void use(String s) { System.out.println(s.length()); }
    static void log(String s) { System.out.println(s); }

    void containsKeyThenGet(String k) { if (CITIES.containsKey(k)) use(CITIES.get(k)); }
    void loopOverKeys() { for (String k : CITIES.keySet()) use(CITIES.get(k)); }
    void loopOverEntries() { for (var e : CITIES.entrySet()) use(e.getValue()); }
    void getIntoLocal(String k) { String c = CITIES.get(k); if (c != null) use(c); }
    void computeIfAbsent(String k) { groups.computeIfAbsent(k, x -> new ArrayList<>()).add("a"); }
    void multimapByHand(String k) {
        List<String> l = groups.get(k);
        if (l == null) { l = new ArrayList<>(); groups.put(k, l); }
        l.add("a");
    }
    void putIfAbsentThenGet(String k) { groups.putIfAbsent(k, new ArrayList<>()); groups.get(k).add("a"); }
    void mergeCount(Map<String, Integer> m, String k) { int n = m.merge(k, 1, Integer::sum); log("" + n); }
    void countWithDefault(Map<String, Integer> m, String k) { m.put(k, m.getOrDefault(k, 0) + 1); }
    void drainWithIsEmpty() { while (!queue.isEmpty()) use(queue.poll()); }
    void drainWithPoll() { String s; while ((s = queue.poll()) != null) use(s); }
    void readLines(BufferedReader r) throws IOException { String s; while ((s = r.readLine()) != null) use(s); }
    void readLinesFor(BufferedReader r) throws IOException { for (String s = r.readLine(); s != null; s = r.readLine()) use(s); }
    String lazyField() { if (cache == null) cache = "x".repeat(3); return cache; }
    String lazyWithLog() { if (cache == null) { cache = "x".repeat(3); log("made"); } return cache; }
    static NullIdioms singleton() { if (instance == null) instance = new NullIdioms(); return instance; }
    void fieldTestThenUse() { if (cache != null) use(cache); }
    void fieldTestThenUseTwice() { if (cache != null) { use(cache); use(cache); } }
    void fieldTestLogUse() { if (cache != null) { log("have it"); use(cache); } }
    void fieldEarlyReturn() { if (cache == null) return; log("go"); use(cache); }
    void requireThenField() { Objects.requireNonNull(cache); log("go"); use(cache); }
    void recordTwice(User u) { if (u.mail() != null) use(u.mail()); }
    void recordChain(User u) { if (u.boss() != null && u.boss().mail() != null) use(u.boss().mail()); }
    void recordFieldLog(User u) { if (u.mail() != null) { log("mail"); use(u.mail()); } }
    void ternary(User u) { use(u.mail() != null ? u.mail() : "none"); }
    void walkUp(User u) { for (User x = u; x != null; x = x.boss()) use(x.name()); }
    void walkUpWhile(User u) { while (u.boss() != null) { u = u.boss(); } use(u.name()); }
    void optional(User u) { Optional.ofNullable(u.mail()).ifPresent(NullIdioms::use); }
    void optionalOr(User u) { use(Optional.ofNullable(u.mail()).orElse("none")); }
    void requireElse(User u) { use(Objects.requireNonNullElse(u.mail(), "none")); }
    void streamFilter(List<User> us) { us.stream().map(User::mail).filter(Objects::nonNull).forEach(NullIdioms::use); }
    void streamFilterGetter(List<User> us) { us.stream().filter(u -> u.mail() != null).map(u -> u.mail().trim()).forEach(NullIdioms::use); }
    List<String> streamList(List<User> us) { return us.stream().map(User::mail).filter(Objects::nonNull).toList(); }
    void fileName(Path p) { use(p.getFileName().toString()); }
    void parentDirs(Path p) throws IOException { Files.createDirectories(p.getParent()); }
    void listDir(File f) { for (File x : f.listFiles()) use(x.getName()); }
    void property() { use(System.getProperty("user.dir")); }
    void propertyDefault() { use(System.getProperty("nope", "x")); }
    void resource() throws IOException { try (InputStream in = NullIdioms.class.getResourceAsStream("/a.txt")) { in.readAllBytes(); } }
    void exceptionMessage(Exception e) { use(e.getMessage()); }
    void instanceOf(@Nullable Object o) { if (o instanceof String s) use(s); }
    void switchNull(@Nullable String s) { switch (s) { case null -> log("no"); default -> use(s); } }
    boolean blank(@Nullable String s) { return s == null || s.isEmpty(); }
    static boolean isSet(@Nullable String s) { return s != null && !s.isEmpty(); }
    void ownHelper(@Nullable String s) { if (isSet(s)) use(s); }
    void lambdaCapture(@Nullable String s) { if (s != null) { Runnable r = () -> use(s); r.run(); } }
    void flagged(@Nullable String s) { boolean ok = s != null; if (ok) use(s); }
    void assertion(@Nullable String s) { assert s != null; use(s); }
    void firstOrNull(List<String> l) { String best = null; for (String s : l) if (best == null || s.length() > best.length()) best = s; if (best != null) use(best); }
    void concurrent(ConcurrentHashMap<String, String> m) { String v = m.get("a"); if (v == null) { v = "b"; m.put("a", v); } use(v); }
    void finallyClose(Path p) throws IOException { BufferedReader r = null; try { r = Files.newBufferedReader(p); r.readLine(); } finally { if (r != null) r.close(); } }
    void setThenUse() { user = new User("a", null, null); log("set"); use(user.name()); }
    void equalsConstant(@Nullable String s) { if ("yes".equals(s)) use(s); }

    public static void main(String[] args) throws Exception {
        if (args.length < 99) return;
        NullIdioms it = new NullIdioms();
        it.containsKeyThenGet("a");
        it.loopOverKeys();
        it.loopOverEntries();
        it.getIntoLocal("a");
        it.computeIfAbsent("a");
        it.multimapByHand("a");
        it.putIfAbsentThenGet("a");
        it.mergeCount(new HashMap<>(), "a");
        it.countWithDefault(new HashMap<>(), "a");
        it.drainWithIsEmpty();
        it.drainWithPoll();
        it.readLines(new BufferedReader(new StringReader("")));
        it.readLinesFor(new BufferedReader(new StringReader("")));
        it.lazyField();
        it.lazyWithLog();
        singleton();
        it.fieldTestThenUse();
        it.fieldTestThenUseTwice();
        it.fieldTestLogUse();
        it.fieldEarlyReturn();
        it.requireThenField();
        it.recordTwice(new User("a", null, null));
        it.recordChain(new User("a", null, null));
        it.recordFieldLog(new User("a", null, null));
        it.ternary(new User("a", null, null));
        it.walkUp(new User("a", null, null));
        it.walkUpWhile(new User("a", null, null));
        it.optional(new User("a", null, null));
        it.optionalOr(new User("a", null, null));
        it.requireElse(new User("a", null, null));
        it.streamFilter(new ArrayList<>());
        it.streamFilterGetter(new ArrayList<>());
        it.streamList(new ArrayList<>());
        it.fileName(Path.of("a/b"));
        it.parentDirs(Path.of("a/b"));
        it.listDir(new File("a"));
        it.property();
        it.propertyDefault();
        it.resource();
        it.exceptionMessage(new Exception());
        it.instanceOf(null);
        it.switchNull(null);
        it.blank(null);
        isSet(null);
        it.ownHelper(null);
        it.lambdaCapture(null);
        it.flagged(null);
        it.assertion(null);
        it.firstOrNull(new ArrayList<>());
        it.concurrent(new ConcurrentHashMap<>());
        it.finallyClose(Path.of("a/b"));
        it.setThenUse();
        it.equalsConstant(null);
    }
}
