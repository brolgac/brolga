import org.jspecify.annotations.*;
@NullMarked
public class Library {
    static int badURI(java.net.URI x) { return x.getPath().length(); }
    static int badMap(java.util.Map<String,String> x) { return x.get("key").length(); }
    static int badMapOverride(java.util.HashMap<String,String> x) { return x.get("key").length(); }
    static int badPoll(java.util.Queue<String> x) { return x.poll().length(); }
    static int badPeek(java.util.Queue<String> x) { return x.peek().length(); }
    static int badPriority(java.util.PriorityQueue<String> x) { return x.poll().length(); }
    static int badPollFirst(java.util.Deque<String> x) { return x.pollFirst().length(); }
    static int badPollLast(java.util.Deque<String> x) { return x.pollLast().length(); }
    static int badPeekFirst(java.util.Deque<String> x) { return x.peekFirst().length(); }
    static int badPeekLast(java.util.Deque<String> x) { return x.peekLast().length(); }
    static int badProperty() { return System.getProperty("key").length(); }
    static int badEnv() { return System.getenv("key").length(); }
    static int badReader(java.io.BufferedReader x) throws java.io.IOException { return x.readLine().length(); }
    static int badResource() throws java.io.IOException { return Library.class.getResourceAsStream("key").read(); }
    static int badMessage(Throwable x) { return x.getMessage().length(); }
    static String badCause(Throwable x) { return x.getCause().toString(); }
    static class Own extends java.util.HashMap<String,String> {
        @Override public String get(@Nullable Object key) { return "x"; }
    }
    static class Inherited extends java.util.HashMap<String,String> {}
    static int badInherited(Inherited x) { return x.get("key").length(); }
    static class Parent { public String get(Object key) { return "x"; } }
    interface MaybeGetter { @Nullable String get(Object key); }
    static class Both extends Parent implements MaybeGetter {}
    static int safeSuperclassDeclaration(Both x) { return x.get("key").length(); }
    static class NullableParent { public @Nullable String get(Object key) { return null; } }
    interface Getter { String get(Object key); }
    static class Other extends NullableParent implements Getter {}
    static int badSuperclassDeclaration(Other x) { return x.get("key").length(); }
    static int safeOwn(Own x) { return x.get("key").length(); }
    static int safeUnlisted() { return System.getProperty("key","fallback").length(); }
    static int safeTest(java.net.URI x) { String path=x.getPath(); return path==null ? 0 : path.length(); }
}
