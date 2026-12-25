import java.lang.foreign.Arena;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.OffsetTime;
import java.time.Year;
import java.time.YearMonth;
import java.time.ZonedDateTime;
import java.time.chrono.JapaneseDate;
import java.time.chrono.MinguoDate;
import java.time.chrono.ThaiBuddhistDate;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedList;
import java.util.TreeMap;
import java.util.concurrent.ConcurrentHashMap;

public class ClassLibraryInterfaces {
    public static void main(String[] args) {
        Class<?>[] types = {
            Arena.class, StandardCharsets.class, Instant.class, LocalDate.class,
            LocalDateTime.class, LocalTime.class, OffsetTime.class, Year.class, YearMonth.class,
            ZonedDateTime.class, JapaneseDate.class, MinguoDate.class, ThaiBuddhistDate.class,
            ConcurrentHashMap.KeySetView.class, ArrayList.class, LinkedList.class, HashMap.class,
            TreeMap.class, StringBuilder.class,
        };
        for (Class<?> type : types) {
            StringBuilder text = new StringBuilder(type.getName()).append(':');
            for (Class<?> each : type.getInterfaces()) {
                text.append(' ').append(each.getName());
            }
            System.out.println(text);
        }
    }
}
