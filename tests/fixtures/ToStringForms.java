import java.net.URI;
import java.time.DayOfWeek;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.Month;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatterBuilder;
import java.time.zone.ZoneOffsetTransition;
import java.time.zone.ZoneOffsetTransitionRule;
import java.time.zone.ZoneOffsetTransitionRule.TimeDefinition;
import java.util.Locale;

/** Every branch of the text of a zone transition and its rule, a local time, a week field, a locale and a URL. */
public class ToStringForms {
    public static void main(String[] args) throws Exception {
        var one = ZoneOffset.ofHours(1);
        var two = ZoneOffset.ofHours(2);
        for (var month : new Month[] {Month.MARCH, Month.OCTOBER}) {
            for (int dom : new int[] {-3, -1, 5, 28}) {
                for (var dow : new DayOfWeek[] {null, DayOfWeek.SUNDAY}) {
                    for (var time : new LocalTime[] {LocalTime.of(1, 0), LocalTime.of(23, 30), LocalTime.MIDNIGHT}) {
                        for (var def : TimeDefinition.values()) {
                            boolean midnight = time.equals(LocalTime.MIDNIGHT);
                            System.out.println(ZoneOffsetTransitionRule.of(month, dom, dow, time, midnight, def, one, one, two));
                            System.out.println(ZoneOffsetTransitionRule.of(month, dom, dow, time, false, def, one, two, one));
                        }
                    }
                }
            }
        }
        System.out.println(ZoneOffsetTransition.of(LocalDateTime.of(2020, 3, 29, 1, 0), one, two));
        System.out.println(ZoneOffsetTransition.of(LocalDateTime.of(2020, 10, 25, 2, 0), two, one));
        for (int h : new int[] {0, 9, 10, 23}) {
            for (int m : new int[] {0, 5, 59}) {
                for (int s : new int[] {0, 7, 30}) {
                    for (int n : new int[] {0, 1, 1000, 1_000_000, 120_000_000, 123_456_000, 999_999_999}) {
                        System.out.println(LocalTime.of(h, m, s, n));
                    }
                }
            }
        }
        for (char letter : "YcewW".toCharArray()) {
            for (int count = 1; count <= 5; count++) {
                try {
                    System.out.println(new DateTimeFormatterBuilder().appendPattern(String.valueOf(letter).repeat(count))
                            .toFormatter());
                } catch (IllegalArgumentException e) {
                    System.out.println(letter + " " + count + " refused");
                }
            }
        }
        for (var l : new String[] {"", "de", "de-DE", "und-DE", "de-DE-POSIX", "de-x-lvariant-AB", "zh-Hant",
                "zh-Hant-TW", "ja-JP-u-ca-japanese", "th-u-nu-thai", "de-POSIX", "und-Latn", "en-a-foo"}) {
            System.out.println("[" + Locale.forLanguageTag(l) + "]");
        }
        System.out.println("[" + Locale.of("de", "", "v") + "][" + Locale.of("", "", "v") + "]["
                + Locale.of("ja", "JP", "JP") + "][" + Locale.of("th", "TH", "TH") + "]");
        for (var u : new String[] {"http://a/b?c#d", "http://user@host:8/p", "file:/x", "file:///x", "http://h",
                "ftp://h/?", "http://h#", "jar:file:/a.jar!/b"}) {
            System.out.println(URI.create(u).toURL());
        }
    }
}
