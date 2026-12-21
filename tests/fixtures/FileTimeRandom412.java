import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.FileTime;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Random;
import java.util.concurrent.TimeUnit;

public class FileTimeRandom412 {
    private static void show(String label, FileTime time) {
        StringBuilder line = new StringBuilder(label + " " + time + " ms " + time.toMillis()
                + " i " + time.toInstant() + " h " + time.hashCode());
        for (TimeUnit unit : TimeUnit.values()) {
            line.append(' ').append(time.to(unit));
        }
        System.out.println(line);
    }

    public static void main(String[] args) throws Exception {
        Random random = new Random(412);
        long[] seconds = {Instant.MIN.getEpochSecond(), Instant.MAX.getEpochSecond(),
                -86401, -61, -60, -2, -1, 0, 1, 86399, 9223372036L, 9223372037L,
                -9223372037L, -9223372036L};
        int[] nanos = {0, 1, 999999, 500000000, 999999999};
        List<FileTime> all = new ArrayList<>();
        for (long second : seconds) {
            for (int nano : nanos) {
                FileTime time = FileTime.from(Instant.ofEpochSecond(second, nano));
                all.add(time);
                show("instant " + second + " " + nano, time);
            }
        }
        for (int i = 0; i < 40; i++) {
            TimeUnit unit = TimeUnit.values()[random.nextInt(7)];
            long value = random.nextLong() >> random.nextInt(64);
            FileTime time = FileTime.from(value, unit);
            all.add(time);
            show("unit " + value + " " + unit, time);
            FileTime millis = FileTime.fromMillis(value);
            all.add(millis);
            show("millis " + value, millis);
        }
        long order = 0;
        for (FileTime a : all) {
            for (FileTime b : all) {
                order = order * 31 + Integer.signum(a.compareTo(b)) * 3
                        + (a.equals(b) ? 1 : 0);
            }
        }
        System.out.println("order " + order);

        show("source millis", FileTime.fromMillis(-1500));
        show("source unit", FileTime.from(-1500, TimeUnit.MILLISECONDS));
        show("source instant", FileTime.from(Instant.ofEpochMilli(-1500)));

        Path file = Files.createTempFile("file-time-read-", ".tmp");
        Files.setLastModifiedTime(file, FileTime.from(-1500, TimeUnit.MILLISECONDS));
        FileTime read = Files.getLastModifiedTime(file);
        System.out.print("read " + read + " ms " + read.toMillis());
        for (TimeUnit unit : TimeUnit.values()) {
            System.out.print(" " + unit + "=" + read.to(unit));
        }
        System.out.println();
        Files.delete(file);
    }
}
