import java.util.Locale;
import java.util.Scanner;
import java.util.function.Supplier;

/**
 * Objects that read a default locale when they are made or reset, and a program that changes the
 * default in between. A line names the locale its result depends on, as in DefaultLocaleCalls.
 */
public class LocaleTransitions {
    enum Needs {
        NONE,
        FORMAT,
        MISSING
    }

    static void show(Needs needs, String label, Supplier<Object> call) {
        String head = "[" + needs.name().charAt(0) + "] " + label + " | ";
        try {
            System.out.println(head + call.get());
        } catch (RuntimeException e) {
            System.out.println(head + "THROWS " + e.getClass().getSimpleName());
        }
    }

    /** Runs the call with the format default set to {@code locale}, and puts the old one back. */
    static Object under(Locale locale, Supplier<Object> call) {
        Locale before = Locale.getDefault(Locale.Category.FORMAT);
        Locale.setDefault(Locale.Category.FORMAT, locale);
        try {
            return call.get();
        } finally {
            Locale.setDefault(Locale.Category.FORMAT, before);
        }
    }

    public static void main(String[] args) {
        // A reset scanner reads the default of the moment, whichever default it started with.
        show(Needs.NONE, "reset to US", () -> {
            Scanner scanner = new Scanner("1,234");
            return under(Locale.US, () -> scanner.reset().nextInt());
        });
        show(Needs.MISSING, "reset to Germany", () -> {
            Scanner scanner = new Scanner("1,234");
            return under(Locale.GERMANY, () -> scanner.reset().nextDouble());
        });
        show(Needs.MISSING, "reset to Germany, int", () -> {
            Scanner scanner = new Scanner("1.234");
            return under(Locale.GERMANY, () -> scanner.reset().nextInt());
        });
        show(Needs.FORMAT, "reset to the same default", () -> {
            Scanner scanner = new Scanner("1,234");
            return scanner.reset().nextInt();
        });
        // Without a reset, the scanner keeps the locale it was made with.
        show(Needs.FORMAT, "kept across a change to Germany", () -> {
            Scanner scanner = new Scanner("1,234");
            return under(Locale.GERMANY, () -> scanner.nextInt());
        });
        show(Needs.FORMAT, "kept across a change to US", () -> {
            Scanner scanner = new Scanner("1,234");
            return under(Locale.US, () -> scanner.nextInt());
        });
        // A scanner made under a locale the program names reads in it.
        show(Needs.MISSING, "made under Germany", () -> under(Locale.GERMANY, () -> new Scanner("1,234").nextDouble()));
        show(Needs.MISSING, "made under N'Ko", () -> under(Locale.of("nqo", "GN"), () -> new Scanner("1،234").hasNextInt()));
        show(Needs.MISSING, "made under N'Ko, read", () -> under(Locale.of("nqo", "GN"), () -> new Scanner("1،234").nextInt()));
        show(Needs.NONE, "made under US", () -> under(Locale.US, () -> new Scanner("1,234").nextInt()));
        show(Needs.NONE, "made under Germany, not a number", () -> under(Locale.GERMANY, () -> new Scanner("1..2").hasNextInt()));
    }
}
