package tp;

public class BadCal extends BaseCal {
    public BadCal() {
        throw new IllegalStateException("BadCal refuses");
    }

    public String getId() { return "Bad"; }
    public String getCalendarType() { return "bad"; }
}
