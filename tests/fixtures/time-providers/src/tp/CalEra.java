package tp;

import java.time.chrono.Era;

public enum CalEra implements Era {
    BEFORE, AFTER;

    public int getValue() {
        return ordinal();
    }
}
