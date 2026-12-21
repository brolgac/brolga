/** Asks about tasks without ever starting one. */
public class TaskNoStart {
    public static void main(String[] args) {
        System.out.println("live " + Tasks.live());
        Tasks.yieldNow();
        System.out.println("yielded");
    }
}
