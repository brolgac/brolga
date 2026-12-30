package brolga.internal.httpclient;

import java.util.HashSet;
import java.util.Locale;
import java.util.Set;

import brolga.internal.http.Grammar;

/** The system properties the {@code java.net.http} module page lists, as far as they are used. */
final class Settings {
    private Settings() {}

    /** The property's number, or {@code ordinary} when there is none that parses. */
    static long number(String name, long ordinary) {
        String text = System.getProperty(name);
        if (text == null) {
            return ordinary;
        }
        try {
            return Long.parseLong(text.strip());
        } catch (NumberFormatException ignored) {
            return ordinary;
        }
    }

    /** Basic for tunnels is off unless the program's list leaves it out (probe `Probe3`). */
    static boolean tunnelAllowsBasic() {
        String listed = System.getProperty("jdk.http.auth.tunneling.disabledSchemes", "Basic");
        for (String scheme : Grammar.split(listed, ',')) {
            if (scheme.strip().equalsIgnoreCase("Basic")) {
                return false;
            }
        }
        return true;
    }

    /** The program's own login for a tunnel, or null where its scheme is off (probe `Probe5`). */
    static String tunnelSends(String own) {
        return Authentication.isBasic(own.strip()) && !tunnelAllowsBasic() ? null : own;
    }

    /** As {@link #number}, where 0 or less means that there is no limit. */
    static long limit(String name, long ordinary) {
        long value = number(name, ordinary);
        return value <= 0 ? Long.MAX_VALUE : value;
    }

    /** Whether {@code jdk.http.auth.proxying.disabledSchemes} names Basic, as it is now. */
    static boolean noBasicToProxy() {
        String text = System.getProperty("jdk.http.auth.proxying.disabledSchemes");
        if (text != null) {
            for (String name : Grammar.split(text, ',')) {
                if (name.strip().equalsIgnoreCase("basic")) {
                    return true;
                }
            }
        }
        return false;
    }

    private static final Set<String> RESTRICTED = Set.of(Grammar.CONNECTION_KEY,
            Grammar.CONTENT_LENGTH_KEY, Grammar.EXPECT_KEY, Grammar.HOST_KEY, Grammar.UPGRADE_KEY);

    /** Read once, as the property is not for a running program to change. */
    private static final Set<String> ALLOWED = allowed();

    private static Set<String> allowed() {
        Set<String> names = new HashSet<>();
        String text = System.getProperty("jdk.httpclient.allowRestrictedHeaders");
        if (text != null) {
            for (String name : Grammar.split(text, ',')) {
                names.add(name.strip().toLowerCase(Locale.ROOT));
            }
        }
        // The publisher alone says how long a body is.
        names.remove(Grammar.CONTENT_LENGTH_KEY);
        return names;
    }

    static boolean isRestricted(String name) {
        String lower = name.toLowerCase(Locale.ROOT);
        return RESTRICTED.contains(lower) && !ALLOWED.contains(lower);
    }
}
