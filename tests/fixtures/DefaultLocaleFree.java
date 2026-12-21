import java.text.MessageFormat;
import java.text.SimpleDateFormat;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Scanner;
import java.util.stream.Collectors;

/**
 * Calls that need no locale data and so print the same under every default locale, including
 * one the library has no data for. The test runs this under many environments.
 */
public class DefaultLocaleFree {
    public static void main(String[] args) {
        System.out.println(1.5 + " " + 1234567 + " " + 1e10 + " " + 'x' + " " + true + " " + (float) 0.1);
        System.out.println(String.format("%s files, %b %c %08x %o %h", "three", true, 'x', 255, 8, "hi"));
        System.out.println(String.format("%10s|%-10s|%S", "right", "left", "upper"));
        System.out.println(String.format(Locale.ROOT, "%d %,d %.2f %e", 1234567, 1234567, 1234.5, 1234.5));
        System.out.println(String.format(Locale.US, "%d %,d %.2f", 1234567, 1234567, 1234.5));
        LocalDate day = LocalDate.of(2026, 12, 11);
        System.out.println(day + " " + DateTimeFormatter.ofPattern("yyyy-MM-dd").format(day));
        System.out.println(DateTimeFormatter.ISO_LOCAL_DATE_TIME.format(LocalDateTime.of(2026, 12, 11, 10, 15, 30)));
        System.out.println(DateTimeFormatter.ofPattern("HH:mm:ss.SSS").format(LocalDateTime.of(2026, 12, 11, 10, 15, 30, 5_000_000)));
        System.out.println(LocalDateTime.parse("2026-12-11T10:15:30").plusDays(30));
        System.out.println(Integer.parseInt("-42") + Long.parseLong("7") + Double.parseDouble("2.5"));
        Scanner scanner = new Scanner("42 -7 +8 007 1e3 NaN word 12abc");
        System.out.println(scanner.nextInt() + " " + scanner.nextInt() + " " + scanner.nextInt() + " " + scanner.nextInt()
                + " " + scanner.nextDouble() + " " + scanner.nextDouble() + " " + scanner.next() + " " + scanner.hasNextInt());
        List<String> words = new ArrayList<>(List.of("pear", "Apple", "fig"));
        words.sort(null);
        System.out.println(words.stream().collect(Collectors.joining(",")));
        System.out.println("MiXed".toUpperCase(Locale.ROOT) + " " + "MiXed".toLowerCase(Locale.ROOT));
        System.out.println(Locale.US.getDisplayName(Locale.ENGLISH) + " " + Locale.ROOT.toLanguageTag());
        // An explicit locale or symbol set decides the result, whatever the default is.
        System.out.println(new SimpleDateFormat("yyyy", Locale.US).getCalendar().getCalendarType());
        System.out.println(new MessageFormat("{0,choice,0#{1,number}}", Locale.US).format(new Object[] {0, 1234}));
        System.out.println(Locale.forLanguageTag("no-Latn-NO-x-lvariant-NY").toLanguageTag());
        System.out.println(Locale.forLanguageTag("") == Locale.ROOT);
    }
}
