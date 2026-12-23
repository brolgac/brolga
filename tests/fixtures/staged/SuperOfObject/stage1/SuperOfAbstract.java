/** `super` calls whose method is abstract by the time they run. */
public class SuperOfAbstract {
    interface Call {
        Object run();
    }

    static void report(String name, Call call) {
        try {
            System.out.println(name + " returned " + call.run());
        } catch (AbstractMethodError e) {
            System.out.println(name + " " + e.getMessage());
            e.printStackTrace();
        }
    }

    static int first() {
        System.out.println("first argument");
        return 1;
    }

    static long second() {
        System.out.println("second argument");
        return 2;
    }

    public static void run(String[] args) {
        report("of Object", () -> new UnderDescribed().toString());
        report("method reference", () -> new UnderDescribed().referred());
        report("arguments", () -> new UnderMeasured().measured());
        report("handled inside", () -> new UnderMeasured().handled());
        report("inherited", () -> new UnderKept().kept());
        report("own interface", () -> new Square().counted());
        report("inherited by an interface", () -> new Tally().counted());
        report("interface with no body above", () -> new Listing().counted());
        report("first of two interfaces", () -> new Parcel().charged());
        report("overpass", () -> new Parrot().echo());
        // Never true here, so these calls are compiled and do not run.
        if (args.length > 0) {
            report("dormant", () -> new Dormant().never());
            report("dormant overpass", () -> new Parrot().echo());
        }
    }
}
