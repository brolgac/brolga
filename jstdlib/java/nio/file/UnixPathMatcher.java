package java.nio.file;

import java.util.Locale;
import java.util.regex.Pattern;
import java.util.regex.PatternSyntaxException;

final class UnixPathMatcher {
    private UnixPathMatcher() {
    }

    static PathMatcher of(String syntaxAndPattern) {
        int colon = syntaxAndPattern.indexOf(':');
        if (colon < 0) {
            throw new IllegalArgumentException();
        }
        String syntax = syntaxAndPattern.substring(0, colon);
        String pattern = syntaxAndPattern.substring(colon + 1);
        String regex;
        switch (syntax.toLowerCase(Locale.ROOT)) {
            case "glob":
                regex = globRegex(pattern);
                break;
            case "regex":
                regex = pattern;
                break;
            default:
                throw new UnsupportedOperationException("Syntax '" + syntax + "' not recognized");
        }
        Pattern compiled = Pattern.compile(regex);
        return path -> compiled.matcher(path.toString()).matches();
    }

    /**
     * Appends the character class that starts at {@code start}, and returns the index of its end.
     *
     * <p>A hyphen first in the class, or first after {@code !}, stands for itself, and so does one
     * last in the class. Any other hyphen makes a range with the character before it, which must not
     * be part of a range already. A leading {@code ^} is an ordinary character that starts no range.
     *
     * <p>The end of a range goes into the regular expression as it is, as on the JVM, so a range that
     * ends in a bracket is refused there.
     */
    private static int appendClass(String glob, int start, StringBuilder regex) {
        int length = glob.length();
        int at = start + 1;
        regex.append("[[^/]&&[");
        if (glob.startsWith("^", at)) {
            regex.append("\\^");
            at++;
        } else {
            if (glob.startsWith("!", at)) {
                regex.append('^');
                at++;
            }
            if (glob.startsWith("-", at)) {
                regex.append('-');
                at++;
            }
        }
        int rangeStart = -1;
        while (at < length) {
            char member = glob.charAt(at);
            if (member == ']') {
                regex.append("]]");
                return at;
            }
            if (member == '/') {
                throw new PatternSyntaxException("Explicit 'name separator' in class", glob, at);
            }
            if (member != '-') {
                if (member == '\\' || member == '[' || member == '&' && glob.startsWith("&", at + 1)) {
                    regex.append('\\');
                }
                regex.append(member);
                rangeStart = at++;
                continue;
            }
            if (rangeStart < 0) {
                throw new PatternSyntaxException("Invalid range", glob, at);
            }
            if (++at == length) {
                throw new PatternSyntaxException("Missing ']", glob, length);
            }
            char last = glob.charAt(at);
            if (last == ']') {
                regex.append('-');
                continue;
            }
            if (last < glob.charAt(rangeStart)) {
                throw new PatternSyntaxException("Invalid range", glob, rangeStart);
            }
            regex.append('-').append(last);
            rangeStart = -1;
            at++;
        }
        throw new PatternSyntaxException("Missing ']", glob, length - 1);
    }

    private static String globRegex(String glob) {
        StringBuilder regex = new StringBuilder("^");
        boolean group = false;
        for (int i = 0; i < glob.length(); i++) {
            char c = glob.charAt(i);
            switch (c) {
                case '*':
                    if (i + 1 < glob.length() && glob.charAt(i + 1) == '*') {
                        regex.append(".*");
                        i++;
                    } else {
                        regex.append("[^/]*");
                    }
                    break;
                case '?':
                    regex.append("[^/]");
                    break;
                case '\\':
                    if (++i == glob.length()) {
                        throw new PatternSyntaxException("No character to escape", glob, i - 1);
                    }
                    char literal = glob.charAt(i);
                    if (".()|+^$[]{*?\\".indexOf(literal) >= 0) {
                        regex.append('\\');
                    }
                    regex.append(literal);
                    break;
                case '[':
                    i = appendClass(glob, i, regex);
                    break;
                case '{':
                    if (group) {
                        throw new PatternSyntaxException("Cannot nest groups", glob, i);
                    }
                    group = true;
                    regex.append("(?:(?:");
                    break;
                case ',':
                    regex.append(group ? ")|(?:" : ",");
                    break;
                case '}':
                    if (group) {
                        group = false;
                        regex.append("))");
                    } else {
                        regex.append('}');
                    }
                    break;
                default:
                    if (".()|+^$@%]".indexOf(c) >= 0) {
                        regex.append('\\');
                    }
                    regex.append(c);
            }
        }
        if (group) {
            throw new PatternSyntaxException("Missing '}", glob, glob.length() - 1);
        }
        return regex.append('$').toString();
    }
}
