/** Missing: {@code ClassLoader.getResources} and {@code getSystemResources} returning URLs. */
public class ResourceUrls {
    public static void main(String[] args) throws Exception {
        System.out.println(ClassLoader.getSystemClassLoader().getResources("missing").hasMoreElements());
    }
}
