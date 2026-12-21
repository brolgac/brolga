package brolga.internal;

import java.util.Locale;

/**
 * A region zone, which {@code java.time} prints by a name from the locale data. The names hang off
 * the zone, so a program that makes no region zone links none of them.
 */
public interface NamedZone {
    /** The name in a column of {@link ZoneTextNames#get}. */
    String __jrtZoneName(Locale locale, int column);

    /** Whether the JDK prints the daylight name at an instant, given whether the rules save then. */
    boolean __jrtNamesDaylight(long second, boolean saving);
}
