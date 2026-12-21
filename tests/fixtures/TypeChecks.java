interface Pet {
    String sound();
}

interface Trainable {
    int tricks();
}

class Animal {
    int legs;
    Animal(int legs) { this.legs = legs; }
}

class Dog extends Animal implements Pet {
    Dog() { super(4); }
    public String sound() { return "woof"; }
}

class Poodle extends Dog implements Trainable {
    public String sound() { return "yip"; }
    public int tricks() { return 5; }
}

class Cat extends Animal implements Pet {
    Cat() { super(4); }
    public String sound() { return "meow"; }
}

public class TypeChecks {
    static void inspect(Object o) {
        System.out.println(o instanceof Object);
        System.out.println(o instanceof Animal);
        System.out.println(o instanceof Dog);
        System.out.println(o instanceof Poodle);
        System.out.println(o instanceof Cat);
        System.out.println(o instanceof Pet);
        System.out.println(o instanceof Trainable);
        System.out.println(o instanceof String);
        System.out.println(o instanceof int[]);
    }

    public static void main(String[] args) {
        Object p = new Poodle();
        Object c = new Cat();
        Object s = "text";
        Object arr = new int[3];
        Object nil = null;

        inspect(p);
        inspect(c);
        inspect(s);
        inspect(arr);
        inspect(nil);

        // Valid casts including null cast
        Dog asDog = (Dog) p;
        Pet asPet = (Pet) p;
        Trainable asTrain = (Trainable) p;
        Poodle nullPoodle = (Poodle) nil;
        System.out.println(asDog.legs);
        System.out.println(asPet.sound());
        System.out.println(asTrain.tricks());
        System.out.println(nullPoodle == null);

        // Failing class cast caught as ClassCastException
        try {
            Dog bad = (Dog) c;
            System.out.println(bad.legs);
        } catch (ClassCastException e) {
            System.out.println("caught-class-cce");
        }

        // Failing interface cast caught as ClassCastException
        try {
            Trainable bad = (Trainable) c;
            System.out.println(bad.tricks());
        } catch (ClassCastException e) {
            System.out.println("caught-iface-cce");
        }
    }
}
