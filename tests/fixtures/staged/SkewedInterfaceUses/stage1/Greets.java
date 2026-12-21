public interface Greets {
    String greet();

    String greetTo(String who);

    default String hi() {
        return "default hi";
    }

    private String secret() {
        return "private";
    }

    static String callSecret(Greets g) {
        return g.secret();
    }
}
