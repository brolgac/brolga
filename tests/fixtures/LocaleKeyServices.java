import java.text.DateFormat;
import java.text.NumberFormat;
import java.text.SimpleDateFormat;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.chrono.Chronology;
import java.time.format.DateTimeFormatter;
import java.time.format.FormatStyle;
import java.util.Date;
import java.util.Calendar;
import java.util.Locale;
import java.util.Scanner;

public class LocaleKeyServices {
    interface Call { Object run() throws Exception; }

    private static void show(String kind, String label, Locale locale, Call call) {
        try {
            System.out.println("[" + kind + "] " + label + " | " + call.run());
        } catch (UnsupportedOperationException e) {
            String result = e.getMessage() != null && e.getMessage().contains(locale.toString())
                    ? "THROWS UnsupportedOperationException" : "WRONG EXCEPTION MESSAGE";
            System.out.println("[" + kind + "] " + label + " | " + result);
        } catch (Exception e) {
            System.out.println("[" + kind + "] " + label + " | " + e.getClass().getSimpleName());
        }
    }

    private static String date(Locale locale) {
        return DateTimeFormatter.ofLocalizedDate(FormatStyle.SHORT).withLocale(locale)
                .format(LocalDate.of(2024, 3, 11));
    }

    private static String legacy(Locale locale) {
        return DateFormat.getDateInstance(DateFormat.SHORT, locale).format(new Date(1710115200000L));
    }

    private static double scan(Locale locale) {
        return new Scanner("12,345.67").useLocale(locale).nextDouble();
    }

    public static void main(String[] args) {
        Locale rg = Locale.forLanguageTag("en-US-u-rg-gbzzzz");
        show("M", "rg date", rg, () -> date(rg));
        show("M", "rg legacy", rg, () -> legacy(rg));
        show("M", "rg time", rg, () -> DateTimeFormatter.ofLocalizedTime(FormatStyle.SHORT)
                .withLocale(rg).format(LocalTime.of(15, 40)));
        show("M", "rg week", rg, () -> DateTimeFormatter.ofPattern("Y-w-e", rg)
                .format(LocalDate.of(2024, 1, 1)));
        show("M", "rg currency", rg, () -> NumberFormat.getCurrencyInstance(rg).format(1234.5));
        show("M", "rg calendar", rg, () -> Calendar.getInstance(rg).getFirstDayOfWeek());
        show("N", "rg number", rg, () -> NumberFormat.getNumberInstance(rg).format(12345.67));
        show("N", "rg explicit month", rg, () -> new SimpleDateFormat("MMMM", rg)
                .format(new Date(1710115200000L)));
        Locale nu = Locale.forLanguageTag("en-US-u-nu-arab");
        show("M", "nu number", nu, () -> NumberFormat.getNumberInstance(nu).format(12345.67));
        show("M", "nu currency", nu, () -> NumberFormat.getCurrencyInstance(nu).format(1234.5));
        show("M", "nu legacy", nu, () -> legacy(nu));
        show("M", "nu scanner", nu, () -> scan(nu));
        show("N", "nu date", nu, () -> date(nu));
        Locale thai = Locale.forLanguageTag("en-US-u-nu-thai");
        show("N", "nu thai scanner", thai, () -> scan(thai));
        Locale ca = Locale.forLanguageTag("en-US-u-ca-buddhist");
        show("M", "ca legacy", ca, () -> legacy(ca));
        show("M", "ca chronology", ca, () -> Chronology.ofLocale(ca).getId());
        show("N", "ca date", ca, () -> date(ca));
        Locale cu = Locale.forLanguageTag("en-US-u-cu-eur");
        show("M", "cu currency", cu, () -> NumberFormat.getCurrencyInstance(cu).format(1234.5));
        show("N", "cu number", cu, () -> NumberFormat.getNumberInstance(cu).format(12345.67));
        Locale tz = Locale.forLanguageTag("en-US-u-tz-uslax");
        show("M", "tz legacy", tz, () -> legacy(tz));
        show("N", "tz date", tz, () -> date(tz));
        Locale fw = Locale.forLanguageTag("en-US-u-fw-mon");
        show("M", "fw week", fw, () -> DateTimeFormatter.ofPattern("Y-w-e", fw)
                .format(LocalDate.of(2024, 1, 1)));
        show("M", "fw calendar", fw, () -> Calendar.getInstance(fw).getFirstDayOfWeek());
        show("N", "fw legacy", fw, () -> legacy(fw));
        for (String key : new String[] {"hc-h23", "cf-account", "ms-metric", "co-phonebk",
                "kk-true", "va-posix", "sd-usca"}) {
            Locale locale = Locale.forLanguageTag("en-US-u-" + key);
            show("N", key + " date", locale, () -> date(locale));
            show("N", key + " number", locale, () -> NumberFormat.getNumberInstance(locale).format(12345.67));
            show("N", key + " currency", locale, () -> NumberFormat.getCurrencyInstance(locale).format(1234.5));
            show("N", key + " scanner", locale, () -> scan(locale));
        }
    }
}
