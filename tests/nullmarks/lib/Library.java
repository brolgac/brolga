package lib;

import org.jspecify.annotations.NullMarked;
import org.jspecify.annotations.Nullable;

@NullMarked
public class Library {
    public static @Nullable String give(@Nullable String maybeText) {
        return maybeText;
    }
}
