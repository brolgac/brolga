package p;

// `m` is package-private, so a method overrides it only from its own package (JVMS 5.4.5).
// `q.B.m` does not override `p.A.m`, `p.C.m` does although `q.B` stands between them, and
// `q.D.m` overrides `B.m` but not `C.m`. Calls from `p` and from `q` reach different methods on
// the same objects.
public class Main {
    public static void main(String[] args) {
        A[] as = { new A(), new q.B(), new C(), new q.D() };
        for (A a : as) System.out.println(a.getClass().getSimpleName() + " call=" + a.call() + " via=" + A.via(a));
        q.B[] bs = { new q.B(), new C(), new q.D() };
        for (q.B b : bs) System.out.println(b.getClass().getSimpleName() + " callB=" + b.callB());
        A only = args.length > 5 ? new A() : new q.B();
        System.out.println("mono " + A.via(only));
    }
}
