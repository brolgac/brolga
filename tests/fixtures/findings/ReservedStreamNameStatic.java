import java.util.ArrayList;
import java.util.stream.Stream;

public class ReservedStreamNameStatic {
    static class Named extends ArrayList<String> {
        static Stream<String> __jrtStream() {
            return Stream.of("mine");
        }
    }

    public static void main(String[] args) {
        System.out.println(new Named().stream().count());
    }
}
