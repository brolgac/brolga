public class Other implements Greets {
    String text = "other";

    public String greet() {
        return "Other " + text.length();
    }

    public String greetTo(String who) {
        return text + " greets " + who;
    }
}
