// `Dog.sound`, `Cat.sound` and `Puppy.sound` are reached only through vtable dispatch on an
// `Animal` receiver; `Animal.describe` is reached only as the inherited vtable entry.

abstract class Animal {
    abstract String sound();

    String describe() {
        return "says " + sound();
    }
}

class Dog extends Animal {
    String sound() {
        return "woof";
    }
}

class Cat extends Animal {
    String sound() {
        return "meow";
    }
}

class Puppy extends Dog {
    String sound() {
        return "yip";
    }
}

public class ReachVirtualOnly {
    static Animal pick(int i) {
        return switch (i % 3) {
            case 0 -> new Dog();
            case 1 -> new Cat();
            default -> new Puppy();
        };
    }

    public static void main(String[] args) {
        for (int i = 0; i < 6; i++) {
            Animal a = pick(i);
            System.out.println(a.describe());
        }
    }
}
