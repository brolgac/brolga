import java.util.Arrays;

public class SystemProperty {
    public static void main(String[] args) {
        System.out.println("args " + Arrays.toString(args) + " greeting=" + System.getProperty("greeting"));
    }
}
