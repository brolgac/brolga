public class Serialization {
    public static void main(String[] args) throws Exception {
        new java.io.ObjectOutputStream(new java.io.ByteArrayOutputStream()).writeObject("x");
    }
}
