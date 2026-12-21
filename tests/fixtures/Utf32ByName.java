/** Looks a charset up by a name that is not a UTF-32 name, and by one the arguments give. */
public class Utf32ByName {
    public static void main(String[] args) throws Exception {
        byte[] encoded = "héllo 😀".getBytes("UTF-8");
        System.out.println(encoded.length + " " + new String(encoded, "utf8").length());
        for (String name : args) {
            System.out.println(name + " " + "A".getBytes(name).length + " " + java.nio.charset.Charset.forName(name));
        }
    }
}
