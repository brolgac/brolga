// Interned strings the program no longer references can be collected, so interning a hundred
// thousand distinct half-kilobyte strings in a small heap finishes. Strings that are still
// referenced keep their identity across the collections, and so do literals.
public class InternRetention {
    public static void main(String[] args) {
        String kept = new String("kept " + args.length).intern();
        String literal = "a literal";
        String again = new String(literal.toCharArray());
        long units = 0;
        int identical = 0;
        for (int i = 0; i < 100_000; i++) {
            String s = ("p".repeat(512) + i).intern();
            units += s.length();
            if (i % 10_000 == 0) {
                System.gc();
                if (new String("kept " + args.length).intern() == kept) {
                    identical++;
                }
                if (again.intern() == literal) {
                    identical++;
                }
            }
        }
        System.out.println(units + " " + identical);
        System.out.println(kept + " " + (kept == new String("kept 0").intern()));
    }
}
