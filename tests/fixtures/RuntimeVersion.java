public class RuntimeVersion {
    public static void main(String[] args) {
        Runtime.Version version = Runtime.version();
        System.out.println(version.feature());
        System.out.println(version.toString());
        System.out.println(version == Runtime.version());
        System.out.println(version.feature() > 0);
        System.out.println(version.toString().startsWith(System.getProperty("java.version")));
    }
}
