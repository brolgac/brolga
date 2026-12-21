package java.nio.file.attribute;

import java.math.BigInteger;
import java.time.Instant;
import java.time.LocalDate;
import java.util.concurrent.TimeUnit;

/** Arithmetic for file times constructed with a TimeUnit, including dates outside Instant's range. */
final class WideFileTime implements FileTime.WideTime {
    private static final BigInteger NANOS_PER_SECOND = BigInteger.valueOf(1_000_000_000L);
    private static final BigInteger NANOS_PER_DAY = BigInteger.valueOf(86_400_000_000_000L);
    private static final BigInteger DAYS_PER_CYCLE = BigInteger.valueOf(146_097);
    private static final BigInteger LONG_MIN = BigInteger.valueOf(Long.MIN_VALUE);
    private static final BigInteger LONG_MAX = BigInteger.valueOf(Long.MAX_VALUE);

    private final BigInteger epochNanos;

    WideFileTime(long value, TimeUnit unit) {
        epochNanos = BigInteger.valueOf(value).multiply(BigInteger.valueOf(unit.toNanos(1)));
    }

    private static BigInteger nanos(Instant instant) {
        return BigInteger.valueOf(instant.getEpochSecond()).multiply(NANOS_PER_SECOND)
                .add(BigInteger.valueOf(instant.getNano()));
    }

    private static long convert(BigInteger nanos, TimeUnit unit) {
        BigInteger value = nanos.divide(BigInteger.valueOf(unit.toNanos(1)));
        if (value.compareTo(LONG_MIN) < 0) {
            return Long.MIN_VALUE;
        }
        if (value.compareTo(LONG_MAX) > 0) {
            return Long.MAX_VALUE;
        }
        return value.longValue();
    }

    @Override
    public long to(TimeUnit unit) {
        return convert(epochNanos, unit);
    }

    @Override
    public Instant toInstant() {
        BigInteger[] parts = epochNanos.divideAndRemainder(NANOS_PER_SECOND);
        if (parts[1].signum() < 0) {
            parts[0] = parts[0].subtract(BigInteger.ONE);
            parts[1] = parts[1].add(NANOS_PER_SECOND);
        }
        if (parts[0].compareTo(BigInteger.valueOf(Instant.MIN.getEpochSecond())) < 0) {
            return Instant.MIN;
        }
        if (parts[0].compareTo(BigInteger.valueOf(Instant.MAX.getEpochSecond())) > 0) {
            return Instant.MAX;
        }
        return Instant.ofEpochSecond(parts[0].longValue(), parts[1].longValue());
    }

    @Override
    public int compareToInstant(Instant other) {
        return Integer.signum(epochNanos.compareTo(nanos(other)));
    }

    @Override
    public int compareToWide(FileTime.WideTime other) {
        return Integer.signum(epochNanos.compareTo(((WideFileTime) other).epochNanos));
    }

    @Override
    public int hashCode() {
        return toInstant().hashCode();
    }

    @Override
    public String toString() {
        BigInteger minNanos = BigInteger.valueOf(Long.MIN_VALUE).multiply(NANOS_PER_SECOND);
        BigInteger maxNanos = BigInteger.valueOf(Long.MAX_VALUE).multiply(NANOS_PER_SECOND)
                .add(BigInteger.valueOf(999_999_999));
        BigInteger printable = epochNanos.compareTo(minNanos) < 0 ? minNanos
                : epochNanos.compareTo(maxNanos) > 0 ? maxNanos.subtract(BigInteger.valueOf(999_999_999))
                : epochNanos;
        BigInteger[] dayParts = printable.divideAndRemainder(NANOS_PER_DAY);
        if (dayParts[1].signum() < 0) {
            dayParts[0] = dayParts[0].subtract(BigInteger.ONE);
            dayParts[1] = dayParts[1].add(NANOS_PER_DAY);
        }
        BigInteger[] cycleParts = dayParts[0].divideAndRemainder(DAYS_PER_CYCLE);
        if (cycleParts[1].signum() < 0) {
            cycleParts[0] = cycleParts[0].subtract(BigInteger.ONE);
            cycleParts[1] = cycleParts[1].add(DAYS_PER_CYCLE);
        }
        LocalDate date = LocalDate.ofEpochDay(cycleParts[1].longValue());
        BigInteger year = BigInteger.valueOf(date.getYear())
                .add(cycleParts[0].multiply(BigInteger.valueOf(400)));
        int wrappedYear = year.intValue();
        int displayedYear = wrappedYear <= 0 ? wrappedYear - 1 : wrappedYear;
        String digits = Long.toString(Math.abs((long) displayedYear));
        while (digits.length() < 4) {
            digits = "0" + digits;
        }
        StringBuilder out = new StringBuilder();
        if (displayedYear < 0) {
            out.append('-');
        }
        out.append(digits).append('-');
        appendTwo(out, date.getMonthValue());
        out.append('-');
        appendTwo(out, date.getDayOfMonth());
        out.append('T');
        long secondOfDay = dayParts[1].divide(NANOS_PER_SECOND).longValue();
        appendTwo(out, (int) (secondOfDay / 3600));
        out.append(':');
        appendTwo(out, (int) (secondOfDay / 60 % 60));
        out.append(':');
        appendTwo(out, (int) (secondOfDay % 60));
        int fraction = dayParts[1].remainder(NANOS_PER_SECOND).intValue();
        if (fraction != 0) {
            String digitsOfSecond = Integer.toString(fraction + 1_000_000_000).substring(1);
            int end = digitsOfSecond.length();
            while (digitsOfSecond.charAt(end - 1) == '0') {
                end--;
            }
            out.append('.').append(digitsOfSecond, 0, end);
        }
        return out.append('Z').toString();
    }

    private static void appendTwo(StringBuilder out, int value) {
        if (value < 10) {
            out.append('0');
        }
        out.append(value);
    }
}
