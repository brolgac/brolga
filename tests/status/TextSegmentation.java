import java.text.Normalizer;

/** Missing: {@code BreakIterator}, {@code Collator} and {@code Normalizer}. */
public class TextSegmentation {
    public static void main(String[] args) {
        System.out.println(Normalizer.normalize("a", Normalizer.Form.NFC));
    }
}
