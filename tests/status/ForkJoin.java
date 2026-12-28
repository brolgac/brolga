import java.util.concurrent.CountedCompleter;

/** Missing: {@code CountedCompleter}. */
public class ForkJoin {
    public static void main(String[] args) {
        new CountedCompleter<Void>() {
            @Override
            public void compute() {
                tryComplete();
            }
        }.invoke();
    }
}
