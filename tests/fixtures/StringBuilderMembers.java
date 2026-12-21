/** Every StringBuilder and StringBuffer member, including the bad-index and null cases. */
public class StringBuilderMembers {
    interface Body {
        Object run() throws Throwable;
    }

    static void t(String n, Body r) {
        try {
            Object o = r.run();
            System.out.println(n + " = " + o);
        } catch (NullPointerException e) {
            // The JVM's helpful messages name its own locals, so only the type is compared.
            System.out.println(n + " -> NullPointerException");
        } catch (Throwable e) {
            System.out.println(n + " -> " + e.getClass().getName() + ": " + e.getMessage());
        }
    }

    static StringBuilder sb() { return new StringBuilder("abc"); }
    public static void main(String[] a) {
        t("charAt", () -> sb().charAt(3));
        t("charAt-", () -> sb().charAt(-1));
        t("setCharAt", () -> { StringBuilder s = sb(); s.setCharAt(3, 'x'); return s; });
        t("deleteCharAt", () -> sb().deleteCharAt(3));
        t("delete -1", () -> sb().delete(-1, 2));
        t("delete 2,1", () -> sb().delete(2, 1));
        t("delete 4,5", () -> sb().delete(4, 5));
        t("delete 1,9", () -> sb().delete(1, 9));
        t("delete 3,3", () -> sb().delete(3, 3));
        t("insert 4 str", () -> sb().insert(4, "x"));
        t("insert -1 str", () -> sb().insert(-1, "x"));
        t("insert 4 char", () -> sb().insert(4, 'x'));
        t("insert 4 int", () -> sb().insert(4, 5));
        t("insert 4 obj", () -> sb().insert(4, (Object) null));
        t("insert 4 bool", () -> sb().insert(4, true));
        t("insert 4 dbl", () -> sb().insert(4, 1.5));
        t("insert 4 chars", () -> sb().insert(4, new char[]{'x'}));
        t("insert chars range", () -> sb().insert(1, new char[]{'x','y'}, 1, 2));
        t("insert chars range ok", () -> sb().insert(1, new char[]{'x','y'}, 1, 1));
        t("insert cs range", () -> sb().insert(1, "xyz", 2, 4));
        t("insert cs range bad dst", () -> sb().insert(5, "xyz", 0, 1));
        t("insert cs null", () -> sb().insert(1, (CharSequence) null));
        t("insert cs null range", () -> sb().insert(1, (CharSequence) null, 1, 3));
        t("insert str null", () -> sb().insert(1, (String) null));
        t("insert chars null", () -> sb().insert(1, (char[]) null));
        t("replace", () -> sb().replace(1, 9, "XY"));
        t("replace -1", () -> sb().replace(-1, 1, "XY"));
        t("replace 4", () -> sb().replace(4, 5, "XY"));
        t("replace 2,1", () -> sb().replace(2, 1, "XY"));
        t("replace null", () -> sb().replace(1, 2, null));
        t("substring", () -> sb().substring(2, 1));
        t("substring 4", () -> sb().substring(4));
        t("substring -1", () -> sb().substring(-1));
        t("subSequence", () -> sb().subSequence(1, 4));
        t("setLength -1", () -> { StringBuilder s = sb(); s.setLength(-1); return s; });
        t("setLength 5", () -> { StringBuilder s = sb(); s.setLength(5); return s.toString().replace('\0', '0') + " " + s.length(); });
        t("getChars", () -> { char[] d = new char[2]; sb().getChars(1, 4, d, 0); return new String(d); });
        t("getChars dst", () -> { char[] d = new char[2]; sb().getChars(0, 3, d, 0); return new String(d); });
        t("getChars neg", () -> { char[] d = new char[2]; sb().getChars(-1, 1, d, 0); return new String(d); });
        t("getChars rev", () -> { char[] d = new char[2]; sb().getChars(2, 1, d, 0); return new String(d); });
        t("getChars dst neg", () -> { char[] d = new char[2]; sb().getChars(0, 1, d, -1); return new String(d); });
        t("appendCodePoint bad", () -> sb().appendCodePoint(-1));
        t("appendCodePoint big", () -> sb().appendCodePoint(0x110000));
        t("appendCodePoint sup", () -> sb().appendCodePoint(0x1F600).length());
        t("append chars bad", () -> sb().append(new char[]{'x'}, 1, 1));
        t("append chars bad2", () -> sb().append(new char[]{'x'}, -1, 1));
        t("append chars null", () -> sb().append((char[]) null));
        t("append cs range bad", () -> sb().append("xyz", 2, 1));
        t("append cs range bad2", () -> sb().append("xyz", 0, 4));
        t("append cs null range", () -> sb().append((CharSequence) null, 1, 3));
        t("append cs null range bad", () -> sb().append((CharSequence) null, 1, 5));
        t("append sb", () -> sb().append(new StringBuilder("q")).append((StringBuffer) null).append((StringBuilder) null));
        t("append float", () -> sb().append(1.0f).append(1e10).append(-0.0).append('c').append(5L).append(new char[]{'z'}));
        t("indexOf", () -> sb().indexOf("c", -5) + " " + sb().indexOf("", 9) + " " + sb().lastIndexOf("", 9) + " " + sb().lastIndexOf("a", -1) + " " + sb().indexOf("bc", 1) + " " + sb().lastIndexOf("abc", 0) + " " + sb().indexOf("", -3) + " " + sb().lastIndexOf("", -3));
        t("indexOf null", () -> sb().indexOf(null));
        t("cap", () -> { StringBuilder s = new StringBuilder(); int c0 = s.capacity(); s.append("12345678901234567"); int c1 = s.capacity(); s.ensureCapacity(100); int c2 = s.capacity(); s.ensureCapacity(-1); s.trimToSize(); int c3 = s.capacity(); return c0 + " " + c1 + " " + c2 + " " + c3 + " " + new StringBuilder("abc").capacity() + " " + new StringBuilder(5).capacity() + " " + new StringBuilder((CharSequence) "ab").capacity(); });
        t("cap2", () -> { StringBuilder s = new StringBuilder(0); s.append('x'); int c1 = s.capacity(); s.append("yy"); return c1 + " " + s.capacity(); });
        t("cap3", () -> { StringBuilder s = new StringBuilder(10); s.ensureCapacity(15); return s.capacity(); });
        t("neg cap", () -> new StringBuilder(-1));
        t("null ctor", () -> new StringBuilder((String) null));
        t("null cs ctor", () -> new StringBuilder((CharSequence) null));
        t("compareTo", () -> sb().compareTo(new StringBuilder("abd")) + " " + sb().compareTo(new StringBuilder("ab")) + " " + new StringBuffer("b").compareTo(new StringBuffer("a")));
        t("reverse", () -> java.util.Arrays.toString(new StringBuilder("a\uD83D\uDE00b\uDC00\uD800").reverse().toString().chars().toArray()));
        t("repeat", () -> sb().repeat('x', 3).repeat(0x1F600, 1).repeat("yz", 2).repeat((CharSequence) null, 1).length());
        t("repeat neg", () -> sb().repeat('x', -1));
        t("repeat cs neg", () -> sb().repeat("x", -1));
        t("repeat cp bad", () -> sb().repeat(-1, 1));
        t("repeat cp bad 0", () -> sb().repeat(-1, 0));
        t("codePointAt", () -> sb().codePointAt(3));
        t("codePointBefore", () -> sb().codePointBefore(0));
        t("codePointBefore4", () -> sb().codePointBefore(4));
        t("codePointCount", () -> sb().codePointCount(2, 1));
        t("offsetByCodePoints", () -> sb().offsetByCodePoints(1, 5));
        t("offsetByCodePoints-", () -> sb().offsetByCodePoints(4, 0));
        t("chars", () -> new StringBuilder("a\uD83D\uDE00").codePoints().count() + " " + sb().chars().count());
        t("equals", () -> {
            StringBuilder x = sb();
            return x.equals(sb()) + " " + x.equals(x);
        });
        t("buffer", () -> new StringBuffer("abc").insert(1, 2.5f).reverse().deleteCharAt(0).replace(0, 1, "Q").append((Object) "o"));
        t("buffer err", () -> new StringBuffer("abc").charAt(5));
        t("buffer err2", () -> new StringBuffer("abc").delete(5, 6));
        t("buffer setLength", () -> { StringBuffer s = new StringBuffer("abc"); s.setLength(-2); return s; });
        t("buffer substring", () -> new StringBuffer("abc").substring(2, 1));
        t("delete big", () -> sb().delete(0, Integer.MAX_VALUE));
        t("deleteCharAt-", () -> sb().deleteCharAt(-1));
        t("setCharAt-", () -> { StringBuilder s = sb(); s.setCharAt(-1, 'x'); return s; });
        t("growth", () -> {
            StringBuilder s = new StringBuilder();
            StringBuilder caps = new StringBuilder();
            for (int i = 0; i < 200; i++) {
                s.append((char) ('a' + i % 26));
                caps.append(s.capacity()).append(',');
            }
            return caps;
        });
        t("insert numbers", () -> new StringBuilder("[]").insert(1, Integer.MIN_VALUE).insert(1, Long.MIN_VALUE)
                .insert(1, -0.0f).insert(1, 'c').insert(0, 0L).append(Integer.MAX_VALUE).append(-1L));
        t("append mixed", () -> new StringBuffer().append(1).append('x').append(2L).append(true).append(3.5)
                .append(4.25f).append((Object) null).append((String) null).append(new char[] {'h', 'i'}, 0, 1)
                .appendCodePoint(0x1F600).append(new StringBuilder("sb"), 0, 1));
        t("setLength shrink grow", () -> {
            StringBuilder s = new StringBuilder("abcdef");
            s.setLength(2);
            s.setLength(4);
            return (int) s.charAt(2) + " " + (int) s.charAt(3) + " " + s.length();
        });
        t("delete then grow", () -> {
            StringBuilder s = new StringBuilder("abcdef");
            s.delete(1, 5);
            s.setLength(4);
            return (int) s.charAt(3);
        });
        t("replace grow", () -> new StringBuilder("abcdef").replace(1, 2, "XYZW").replace(0, 0, "<").replace(9, 9, ">"));
        t("reverse simple", () -> new StringBuilder("hello").reverse());
        t("indexOf all", () -> {
            StringBuilder s = new StringBuilder("abcabc");
            return s.indexOf("bc") + " " + s.indexOf("bc", 2) + " " + s.lastIndexOf("bc") + " " + s.lastIndexOf("bc", 3)
                    + " " + s.indexOf("abcabcd") + " " + s.lastIndexOf("", 2);
        });
        t("codePoints", () -> {
            StringBuilder s = new StringBuilder("a\uD83D\uDE00\uD800b");
            return s.codePointAt(1) + " " + s.codePointAt(2) + " " + s.codePointBefore(3) + " " + s.codePointBefore(2)
                    + " " + s.codePointCount(0, s.length()) + " " + s.offsetByCodePoints(0, 2) + " " + s.codePointAt(3);
        });
        t("chars toArray", () -> java.util.Arrays.toString(new StringBuilder("a\uD83D\uDE00").chars().toArray()) + " "
                + java.util.Arrays.toString(new StringBuffer("a\uD83D\uDE00").codePoints().toArray()));
        t("compareTo many", () -> new StringBuilder().compareTo(new StringBuilder()) + " "
                + new StringBuilder("a").compareTo(new StringBuilder("")) + " "
                + new StringBuilder("\uD83D").compareTo(new StringBuilder("\uFFFF")));
        t("trimToSize", () -> {
            StringBuilder s = new StringBuilder(100);
            s.append("abc");
            s.trimToSize();
            return s.capacity();
        });
        t("repeat sb", () -> new StringBuilder().repeat(new StringBuilder("ab"), 3).repeat('-', 2).repeat(0x10000, 2).length());
    }
}
