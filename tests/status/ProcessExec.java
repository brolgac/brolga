/** Missing: starting other programs ({@code ProcessBuilder}, {@code Process}, {@code ProcessHandle}, {@code Runtime.exec}). */
public class ProcessExec {
    public static void main(String[] args) throws Exception {
        Process process = new ProcessBuilder("true").start();
        System.out.println(process.waitFor());
    }
}
