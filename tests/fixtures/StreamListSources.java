import java.util.*;
import java.util.stream.*;

/** Streams over the library's array-backed lists, and over the chars of a String and a StringBuilder. */
public class StreamListSources {
    static int seen;

    public static void main(String[] args) {
        Map<String, List<String>> lists = new LinkedHashMap<>();
        lists.put("of0", List.of());
        lists.put("of1", List.of("a"));
        lists.put("of2", List.of("a", "b"));
        lists.put("of3", List.of("a", "b", "c"));
        lists.put("copyOf", List.copyOf(new ArrayList<>(List.of("x", "y", "z"))));
        lists.put("toList", Stream.of("p", null, "q").toList());
        lists.put("asList", Arrays.asList("m", null, "o"));
        for (Map.Entry<String, List<String>> e : lists.entrySet()) {
            List<String> list = e.getValue();
            StringBuilder out = new StringBuilder(e.getKey()).append(':');
            out.append(' ').append(list.stream().map(String::valueOf).collect(Collectors.joining(",")));
            seen = 0;
            out.append(" count=").append(list.stream().peek(x -> seen++).count()).append(" peeked=").append(seen);
            seen = 0;
            out.append(" filteredCount=").append(list.stream().peek(x -> seen++).filter(Objects::nonNull).count()).append(" peeked=").append(seen);
            seen = 0;
            out.append(" anyNull=").append(list.stream().peek(x -> seen++).anyMatch(Objects::isNull)).append(" visited=").append(seen);
            seen = 0;
            out.append(" limit1=").append(list.stream().peek(x -> seen++).limit(1).map(String::valueOf).toList()).append(" visited=").append(seen);
            out.append(" skip1=").append(list.stream().skip(1).map(String::valueOf).toList());
            Iterator<String> it = list.stream().iterator();
            out.append(" iter=");
            while (it.hasNext()) {
                out.append(it.next()).append(';');
            }
            Stream<String> s = list.stream();
            s.count();
            try {
                s.count();
            } catch (IllegalStateException ex) {
                out.append(" reuse=").append(ex.getMessage());
            }
            System.out.println(out);
        }

        String[] backing = {"m", "n"};
        List<String> view = Arrays.asList(backing);
        Stream<String> late = view.stream();
        backing[0] = "z";
        view.set(1, "w");
        System.out.println("asList late binding: " + late.toList());

        for (CharSequence text : new CharSequence[] {"8080", "", "héllo", "a😀b", new StringBuilder("12a4")}) {
            String kind = text instanceof String ? "String" : "StringBuilder";
            seen = 0;
            System.out.println(kind + " [" + text + "]: digits=" + text.chars().allMatch(Character::isDigit)
                + " count=" + text.chars().peek(c -> seen++).count() + " peeked=" + seen
                + " sum=" + text.chars().sum()
                + " first2=" + Arrays.toString(text.chars().limit(2).toArray())
                + " codePoints=" + text.codePoints().count()
                + " iter=" + iterate(text.chars().iterator()));
        }
        StringBuilder grows = new StringBuilder("ab");
        IntStream lateChars = grows.chars();
        grows.append("cd");
        System.out.println("StringBuilder late binding: " + lateChars.count());
    }

    static String iterate(PrimitiveIterator.OfInt it) {
        StringBuilder b = new StringBuilder();
        while (it.hasNext()) {
            b.append(it.nextInt()).append(',');
        }
        return b.toString();
    }
}
