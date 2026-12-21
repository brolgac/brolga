/** A field and its instruction are changed to unverifiable forms by the release probe. */
interface InvalidClass006I {
    int VALUE = Integer.parseInt("5");
}

public class InvalidClass006 {
    static class Child implements InvalidClass006I { }

    static int method() {
        Child child = new Child();
        return InvalidClass006I.VALUE;
    }

    public static void main(String[] args) {
        System.out.println(method());
    }
}
