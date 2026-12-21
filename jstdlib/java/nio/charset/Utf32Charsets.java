package java.nio.charset;

/**
 * The three UTF-32 charsets. {@code StandardCharsets} inherits these constants, so reading one
 * initializes this interface and not {@code StandardCharsets}, and a program that reads none and
 * looks no charset up by name never creates them.
 */
interface Utf32Charsets {
    Charset UTF_32 = new Utf32Charset("UTF-32", "UTF_32", "UTF32", true, false);
    Charset UTF_32BE = new Utf32Charset("UTF-32BE", "UTF_32BE", "X-UTF-32BE", false, false);
    Charset UTF_32LE = new Utf32Charset("UTF-32LE", "UTF_32LE", "X-UTF-32LE", false, true);
}
