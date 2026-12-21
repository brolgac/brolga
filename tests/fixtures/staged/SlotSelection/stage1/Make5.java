class Make5 {
    static int a() {
        return new A5().m();
    }

    static int ref() {
        java.util.function.Supplier<A5> make = A5::new;
        return make.get().m();
    }

    static int k() {
        return new K5().hashCode() * 0;
    }
}
