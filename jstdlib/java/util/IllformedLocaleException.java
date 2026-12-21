package java.util;

public class IllformedLocaleException extends RuntimeException {
    private final int errorIndex;

    public IllformedLocaleException() {
        this.errorIndex = -1;
    }

    public IllformedLocaleException(String message) {
        super(message);
        this.errorIndex = -1;
    }

    public IllformedLocaleException(String message, int errorIndex) {
        super(errorIndex < 0 ? message : message + " [at index " + errorIndex + "]");
        this.errorIndex = errorIndex;
    }

    public int getErrorIndex() {
        return errorIndex;
    }
}
