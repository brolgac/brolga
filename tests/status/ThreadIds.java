/** The id of the first thread a program makes. */
public class ThreadIds {
    public static void main(String[] args) {
        System.out.println(new Thread(() -> { }).threadId());
    }
}
