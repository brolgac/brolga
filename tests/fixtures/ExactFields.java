import java.io.IOException;
import java.io.InputStream;
import java.io.PrintStream;

/**
 * Fields that only ever get one class of object, beside fields that some store gives another.
 * Each call has two implementations to choose from.
 */
public class ExactFields {
    static abstract class Animal {
        abstract String kept();

        abstract String late();

        abstract String fixed();

        abstract String mixed();

        abstract String passed();

        abstract String copied();

        abstract String replaced();

        abstract String byLambda();

        abstract String byInner();
    }

    static final class Dog extends Animal {
        String kept() {
            return "dog kept";
        }

        String late() {
            return "dog late";
        }

        String fixed() {
            return "dog fixed";
        }

        String mixed() {
            return "dog mixed";
        }

        String passed() {
            return "dog passed";
        }

        String copied() {
            return "dog copied";
        }

        String replaced() {
            return "dog replaced";
        }

        String byLambda() {
            return "dog byLambda";
        }

        String byInner() {
            return "dog byInner";
        }
    }

    static final class Cat extends Animal {
        String kept() {
            return "cat kept";
        }

        String late() {
            return "cat late";
        }

        String fixed() {
            return "cat fixed";
        }

        String mixed() {
            return "cat mixed";
        }

        String passed() {
            return "cat passed";
        }

        String copied() {
            return "cat copied";
        }

        String replaced() {
            return "cat replaced";
        }

        String byLambda() {
            return "cat byLambda";
        }

        String byInner() {
            return "cat byInner";
        }
    }

    interface Sound {
        String say();
    }

    static final class Bell implements Sound {
        public String say() {
            return "ding";
        }
    }

    static final class Horn implements Sound {
        public String say() {
            return "honk";
        }
    }

    static class Base {
        protected Animal pet = new Dog();

        String replacedPet() {
            return pet.replaced();
        }
    }

    static final class Derived extends Base {
        Derived() {
            pet = new Cat();
        }
    }

    class Swap {
        void swap() {
            innerPet = new Cat();
        }
    }

    static final class Loud extends PrintStream {
        Loud(PrintStream to) {
            super(to, true);
        }

        @Override
        public void println(String line) {
            super.println("loud " + line);
        }
    }

    static final class OneByte extends InputStream {
        @Override
        public int read() {
            return 42;
        }
    }

    private static final Animal fixedPet = new Dog();

    private final Animal keptPet = new Dog();
    private final Sound sound = new Bell();
    private Animal latePet;
    private Animal mixedPet = new Dog();
    private Animal passedPet = new Dog();
    private Animal source = new Cat();
    private Animal copiedPet = new Dog();
    private Animal lambdaPet = new Dog();
    private Animal innerPet = new Dog();

    String keptCall() {
        return keptPet.kept();
    }

    String keptChecks() {
        Dog dog = (Dog) keptPet;
        return (keptPet instanceof Cat) + " " + dog.kept();
    }

    String soundCall() {
        return sound.say();
    }

    String lateCall() {
        return latePet.late();
    }

    String lateChecks() {
        return "" + (latePet instanceof Dog);
    }

    static String fixedCall() {
        return fixedPet.fixed();
    }

    String mixedCall() {
        return mixedPet.mixed();
    }

    String mixedChecks() {
        return "" + (mixedPet instanceof Cat);
    }

    String passedCall() {
        return passedPet.passed();
    }

    void pass(Animal animal) {
        passedPet = animal;
    }

    String copiedCall() {
        return copiedPet.copied();
    }

    String lambdaCall() {
        return lambdaPet.byLambda();
    }

    String innerCall() {
        return innerPet.byInner();
    }

    public static void main(String[] args) throws IOException {
        ExactFields fields = new ExactFields();
        System.out.println(fields.keptCall());
        System.out.println(fields.keptChecks());
        System.out.println(fields.soundCall() + " " + new Horn().say());

        try {
            fields.lateCall();
        } catch (NullPointerException e) {
            System.out.println("null before the first store");
        }
        System.out.println(fields.lateChecks());
        fields.latePet = new Dog();
        System.out.println(fields.lateCall() + " " + fields.lateChecks());

        System.out.println(fixedCall());

        System.out.println(fields.mixedCall() + " " + fields.mixedChecks());
        fields.mixedPet = new Cat();
        System.out.println(fields.mixedCall() + " " + fields.mixedChecks());

        fields.pass(new Cat());
        System.out.println(fields.passedCall());

        fields.copiedPet = fields.source;
        System.out.println(fields.copiedCall());

        System.out.println(new Base().replacedPet());
        System.out.println(new Derived().replacedPet());

        Runnable store = () -> fields.lambdaPet = new Cat();
        store.run();
        System.out.println(fields.lambdaCall());

        fields.new Swap().swap();
        System.out.println(fields.innerCall());

        PrintStream out = System.out;
        System.setOut(new Loud(out));
        System.out.println("out");
        System.setOut(out);

        PrintStream err = System.err;
        System.setErr(new Loud(out));
        System.err.println("err");
        System.setErr(err);

        System.setIn(new OneByte());
        System.out.println(System.in.read());
    }
}
