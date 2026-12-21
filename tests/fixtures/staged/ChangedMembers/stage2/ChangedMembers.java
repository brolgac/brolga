public class ChangedMembers {
    interface Action {
        String run();
    }

    static void probe(String label, Action action) {
        for (int attempt = 0; attempt < 2; attempt++) {
            System.out.println(label);
            try {
                System.out.println("  returned " + action.run());
            } catch (Throwable t) {
                System.out.println("  " + t.getClass().getName() + ": " + t.getMessage());
                System.out.println("  at " + t.getStackTrace()[0]);
                System.out.println("  cause " + t.getCause());
            }
        }
    }

    public static void main(String[] args) {
        probe("virtual on interface, null", () -> Calls.virtualOnInterface(null));
        probe("virtual on interface", () -> Calls.virtualOnInterface(NowInterfaceMaker.make()));
        probe("virtual with arguments", () -> Calls.virtualWithArguments(NowInterfaceMaker.make()));
        probe("virtual Object method on interface",
                () -> Calls.virtualObjectMethodOnInterface(NowInterfaceMaker.make()));
        probe("Object method named on interface",
                () -> Calls.inheritedFromObjectOnInterface(NowInterfaceMaker.make()));
        probe("getfield of now interface", () -> Calls.getFieldOfNowInterface(NowInterfaceMaker.make()));
        probe("getfield of now interface, null", () -> Calls.getFieldOfNowInterface(null));
        probe("interface on class, null", () -> Calls.interfaceOnClass(null));
        probe("interface on class", () -> Calls.interfaceOnClass(NowClassMaker.make()));
        probe("interface Object method on class",
                () -> Calls.interfaceObjectMethodOnClass(NowClassMaker.make()));
        probe("static on now interface", () -> Calls.staticOnNowInterface());
        probe("static on now class", () -> Calls.staticOnNowClass());
        probe("static now instance", () -> Calls.staticNowInstance());
        probe("instance now static", () -> Calls.instanceNowStatic(new Methods()));
        probe("instance now static, null", () -> Calls.instanceNowStatic(null));
        probe("default now static", () -> Calls.defaultNowStatic(new FaceImpl()));
        probe("default now static, null", () -> Calls.defaultNowStatic(null));
        probe("interface static now instance", () -> Calls.interfaceStaticNowInstance());
        probe("super call now static", () -> Calls.superNowStatic(new Child()));
        probe("getstatic int", () -> Calls.getStaticInt());
        probe("getstatic long", () -> Calls.getStaticLong());
        probe("getstatic reference", () -> Calls.getStaticRef());
        probe("putstatic int", () -> Calls.putStaticInt());
        probe("putstatic long", () -> Calls.putStaticLong());
        probe("putstatic reference", () -> Calls.putStaticRef());
        probe("getfield int", () -> Calls.getInstanceInt(new Fields()));
        probe("getfield long", () -> Calls.getInstanceLong(new Fields()));
        probe("getfield reference", () -> Calls.getInstanceRef(new Fields()));
        probe("getfield int, null", () -> Calls.getInstanceInt(null));
        probe("putfield int", () -> Calls.putInstanceInt(new Fields()));
        probe("putfield long", () -> Calls.putInstanceLong(new Fields()));
        probe("putfield reference", () -> Calls.putInstanceRef(new Fields()));
        probe("putfield int, null", () -> Calls.putInstanceInt(null));
        probe("static call does not initialize", () -> Calls.pokeLoud());
        probe("static read does not initialize", () -> Calls.readLoud());
        probe("caught in place", () -> Calls.caughtInPlace(NowInterfaceMaker.make()));
        probe("kept for the handler", () -> {
            NowInterface r = NowInterfaceMaker.make();
            String last = "";
            for (int i = 0; i < 40; i++) {
                last += Calls.keptForHandler(r, i) + ";";
            }
            return last;
        });
        probe("thrown in a loop", () -> Calls.inLoop(NowInterfaceMaker.make()));
        probe("branch not taken", () -> Calls.onlyWhenAsked(false, null));
        probe("branch taken", () -> Calls.onlyWhenAsked(true, null));
        probe("inherited static now instance", () -> Calls.inheritedStatic());
        probe("inherited static field now instance", () -> Calls.inheritedStaticField());
        probe("inherited instance field now static", () -> Calls.inheritedInstanceField());
        probe("interface super call now static", () -> Calls.interfaceSuperNowStatic());
        probe("static on now interface, method gone", () -> Calls.methodGoneToo());
        probe("between new and init", () -> Calls.betweenNewAndInit());
        probe("between new String and init", () -> Calls.betweenNewStringAndInit());
        probe("in try between new and init", () -> Calls.inTryBetweenNewAndInit());
        probe("before super", () -> Calls.beforeSuper());
        probe("in class init", () -> Calls.inClassInit());
        probe("in endless loop", () -> Calls.inEndlessLoop());
        probe("in loop, not reached", () -> Calls.inLoopAfter(3));
        probe("in loop, reached", () -> Calls.inLoopAfter(10));
        probe("in one arm, not taken", () -> Calls.inOneArm(false));
        probe("in one arm, taken", () -> Calls.inOneArm(true));
        probe("in synchronized method", () -> Calls.inSynchronizedMethod());
        probe("protected nested class from a subclass elsewhere", () -> ReachesNested.run());
        try {
            Calls.virtualOnInterface(null);
        } catch (IncompatibleClassChangeError e) {
            e.printStackTrace(System.out);
        }
        System.out.println("done");
    }
}
