// A call to a class that the class path lacks, on a path that does not run.
public class AbsentClass {
    public static void main(String[] args) {
        if (args.length > 0) {
            new Left().out();
        }
        System.out.println("ran");
    }
}

class Left {
    void out() {}
}
