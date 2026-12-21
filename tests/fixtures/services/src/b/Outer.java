package b;

/** A provider can be a public static nested class, named with `$`. */
public class Outer {
    public static class In implements svc.Greeter {
        public In() {
            System.out.println("new Outer$In");
        }

        public String greet() {
            return "Outer$In";
        }
    }
}
