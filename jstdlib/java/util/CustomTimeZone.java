package java.util;

/**
 * The zone of a custom ID, {@code GMT} then a sign, hours, minutes and optional seconds, in the
 * normal form {@link DefaultZone#customId} writes. Its offset is fixed, has no daylight saving time,
 * and may reach 23:59:59, past what {@code ZoneOffset} allows.
 */
final class CustomTimeZone extends TimeZone {
    private int rawOffset;

    CustomTimeZone(String id) {
        setID(id);
        int seconds = Integer.parseInt(id.substring(4, 6)) * 3600 + Integer.parseInt(id.substring(7, 9)) * 60
                + (id.length() > 9 ? Integer.parseInt(id.substring(10, 12)) : 0);
        rawOffset = (id.charAt(3) == '-' ? -seconds : seconds) * 1000;
    }

    @Override
    public int getOffset(long date) {
        return rawOffset;
    }

    @Override
    public int getOffset(int era, int year, int month, int day, int dayOfWeek, int milliseconds) {
        TimeZone.fieldsToMillis(era, year, month, day, dayOfWeek, milliseconds);
        return rawOffset;
    }

    @Override
    public void setRawOffset(int offsetMillis) {
        rawOffset = offsetMillis;
    }

    @Override
    public int getRawOffset() {
        return rawOffset;
    }

    @Override
    public boolean useDaylightTime() {
        return false;
    }

    @Override
    public boolean inDaylightTime(Date date) {
        return false;
    }

    @Override
    Object offsetsFrom1900() {
        return List.of(rawOffset, List.of(), List.of(), rawOffset);
    }

    @Override
    public boolean equals(Object other) {
        return other instanceof CustomTimeZone zone && getID().equals(zone.getID()) && rawOffset == zone.rawOffset;
    }

    @Override
    public int hashCode() {
        return getID().hashCode() ^ rawOffset;
    }

    @Override
    String __jrtShortName(Date date, int offset) {
        return __jrtListedShortName(inDaylightTime(date));
    }
}
