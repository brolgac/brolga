import java.util.ArrayList;
import java.util.List;
import java.util.Spliterator;
import java.util.stream.Stream;

public class ReservedStreamNameBesideOverride {
    static class Named extends ArrayList<String> {
        @Override
        public Spliterator<String> spliterator() {
            return List.of("override").spliterator();
        }

        private Stream<String> __jrtStream() {
            return Stream.of("mine");
        }
    }

    public static void main(String[] args) {
        System.out.println(new Named().stream().count());
    }
}
