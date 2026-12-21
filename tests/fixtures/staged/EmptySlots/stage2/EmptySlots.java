public class EmptySlots {
    interface Call {
        Object run() throws Throwable;
    }

    static void show(String label, Call call) {
        try {
            System.out.println(label + " returned " + call.run());
        } catch (Throwable t) {
            System.out.println(label + " threw " + t);
        }
    }

    public static void main(String[] args) {
        System.out.println("before new");
        Added added = new AddedImpl();
        System.out.println("after new");
        show("Added.m", () -> added.m());
        show("Added.v", () -> {
            added.v();
            return "nothing";
        });
        show("Added.d", () -> added.d(3));
        show("Added.f", () -> added.f());
        show("Added.l", () -> added.l(4L, null));
        show("Added.s", () -> added.s(null));
        show("AddedSub.m", () -> ((Added) new AddedSub()).m());
        show("AddedSub.v", () -> {
            ((Added) new AddedSub()).v();
            return "nothing";
        });

        Base base = new BaseImpl();
        show("Base.m", () -> base.m());
        show("Dflt.m", () -> ((Dflt) new DfltImpl()).m());

        show("VisPkg via Vis", () -> ((Vis) new VisPkg()).m());
        show("VisPkg direct", () -> new VisPkg().m());
        show("VisPriv via Vis", () -> ((Vis) new VisPriv()).m());
        show("VisStatic via Vis", () -> ((Vis) new VisStatic()).m());
        Vis2Base vis2 = new Vis2Impl();
        show("Vis2Impl via Vis2Base", () -> vis2.m(null, 1));
        show("Vis2Impl via Vis2", () -> ((Vis2) vis2).m(null, 1));
        Solo solo = new SoloPkg();
        show("SoloPkg via Solo", () -> solo.m());
        show("SoloPkg direct", () -> new SoloPkg().m());

        show("Both via Left", () -> ((Left) new Both()).k());
        show("Both via Right", () -> ((Right) new Both()).k());
        show("Both via class", () -> Calls.viaBoth(new Both()));
        show("BothSub via Left", () -> ((Left) new BothSub()).k());
        show("BothMerged via Left", () -> ((Left) new BothMerged()).k());
        show("BothMerged via class", () -> Calls.viaBoth(new BothMerged()));

        show("LaterImpl.m", () -> ((Later) new LaterImpl()).m());
        show("LaterSub.m", () -> ((Later) new LaterSub()).m());
        show("LaterViaSuper.m", () -> ((Later) new LaterViaSuper()).m());
        show("LaterPriv.m", () -> ((Later) new LaterPriv()).m());
        show("LaterStatic.m", () -> ((Later) new LaterStatic()).m());

        try {
            added.m();
        } catch (AbstractMethodError e) {
            e.printStackTrace(System.out);
        }
        try {
            ((Later) new LaterSub()).m();
        } catch (AbstractMethodError e) {
            e.printStackTrace(System.out);
        }
        try {
            ((Left) new Both()).k();
        } catch (IncompatibleClassChangeError e) {
            e.printStackTrace(System.out);
        }
        try {
            solo.m();
        } catch (IllegalAccessError e) {
            e.printStackTrace(System.out);
        }
        ((Later) new LaterImpl()).m();
    }
}
