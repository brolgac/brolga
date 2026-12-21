// The first intern of a string returns that string, and later equal strings return it.
public class StringInternIdentity {
    static String made(String text) {
        return new String(text.toCharArray());
    }

    public static void main(String[] args) {
        char[] units = {0x7a, 0xd800, 4, 0x6a, 0, 0x6d};
        String first = new String(units);
        String second = new String(units);
        System.out.println(first.intern() == first);
        System.out.println(second.intern() == first);
        System.out.println(second.intern() == second);
        System.out.println(first.intern() == first.intern());

        String literal = "an interned literal";
        String copy = made(literal);
        System.out.println(copy.intern() == literal);
        System.out.println(copy.intern() == copy);

        int firsts = 0;
        for (int i = 0; i < 200; i++) {
            String fresh = made("fresh " + i);
            if (fresh.intern() == fresh && made("fresh " + i).intern() == fresh) {
                firsts++;
            }
        }
        System.out.println(firsts);
        int seven = args.length + 7;
        System.out.println(made("fresh " + seven).intern() == made("fresh " + seven).intern());
        System.out.println("".intern() == "");
        System.out.println(made("").intern() == "");
    }
}
