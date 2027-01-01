import java.time.LocalDate;
import java.util.Arrays;
import java.util.Optional;

public class ValueClassAnnotations {
    public static void main(String[] args) {
        System.out.println(Arrays.toString(Optional.class.getAnnotations()));
        System.out.println(Arrays.toString(LocalDate.class.getAnnotations()));
    }
}
