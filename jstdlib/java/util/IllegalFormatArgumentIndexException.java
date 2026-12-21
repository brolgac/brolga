package java.util;

/**
 * Thrown when a format specifier's explicit argument index is outside the allowed range. An index
 * too large for an int is recorded as Integer.MIN_VALUE.
 */
final class IllegalFormatArgumentIndexException extends IllegalFormatException {
    private final int index;

    IllegalFormatArgumentIndexException(int index) {
        this.index = index;
    }

    int getIndex() {
        return index;
    }

    @Override
    public String getMessage() {
        return index == Integer.MIN_VALUE ? "Format argument index: (not representable as int)"
                : "Illegal format argument index = " + index;
    }
}
