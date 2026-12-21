// Member resolution and selection through supertypes (JVMS §5.4.3.2-§5.4.3.4, §5.4.6).

class StaticBase {
    static int calls;
    static int counter = 100;

    static int twice(int x) {
        calls++;
        return x * 2;
    }
}

class StaticSub extends StaticBase {}

class StaticSubSub extends StaticSub {}

interface Table {
    int[] VALUES = {7, 11, 13};
    int SIZE = VALUES.length;
}

class TableBase implements Table {}

class TableUser extends TableBase {}

// Defaults: the maximally-specific method wins whatever the interface names sort to.
interface Alpha {
    default String who() {
        return "Alpha";
    }
}

interface Beta extends Alpha {
    default String who() {
        return "Beta";
    }
}

class BothAB implements Alpha, Beta {}

interface Zeta {
    default String who() {
        return "Zeta";
    }
}

interface Eta extends Zeta {
    default String who() {
        return "Eta";
    }
}

class BothZE implements Zeta, Eta {}

class ClassWho {
    public String who() {
        return "ClassWho";
    }
}

// A class method beats a superinterface default.
class ClassBeatsDefault extends ClassWho implements Alpha {}

abstract class AbstractBeta implements Beta {}

class ConcreteBeta extends AbstractBeta {}

// `Middle.super.q()` reaches a default declared on a superinterface of `Middle`.
interface Top {
    default int q() {
        return 1;
    }
}

interface Middle extends Top {}

class UsesMiddleSuper implements Middle {
    public int q() {
        return 10 + Middle.super.q();
    }
}

// A method inherited only from an interface, called through an abstract class.
interface Getter {
    int get();
}

abstract class AbstractGetter implements Getter {
    int twiceGet() {
        return get() * 2;
    }
}

class FiveGetter extends AbstractGetter {
    public int get() {
        return 5;
    }
}

class SevenGetter extends AbstractGetter {
    public int get() {
        return 7;
    }
}

abstract class LoneAbstractGetter implements Getter {}

class LoneGetter extends LoneAbstractGetter {
    public int get() {
        return 42;
    }
}

// `Object` methods called through an interface type.
interface Marker {}

class MarkedThing implements Marker {
    final int id;

    MarkedThing(int id) {
        this.id = id;
    }

    @Override
    public String toString() {
        return "MarkedThing#" + id;
    }

    @Override
    public int hashCode() {
        return id * 31;
    }

    @Override
    public boolean equals(Object other) {
        return other instanceof MarkedThing m && m.id == id;
    }
}

class PlainMarked implements Marker {}

// Private interface and private nestmate methods.
interface Secretive {
    private int secret() {
        return 99;
    }

    default int reveal() {
        return secret() + 1;
    }
}

class KeepsSecret implements Secretive {}

public class MemberResolution {
    private int hidden = 3;

    private int peek() {
        return hidden * 4;
    }

    class Inner {
        int viaOuter() {
            return peek();
        }
    }

    static String whoOf(Alpha a) {
        return a.who();
    }

    static String whoOfZeta(Zeta z) {
        return z.who();
    }

    static int viaAbstract(AbstractGetter g) {
        return g.get();
    }

    public static void main(String[] args) {
        System.out.println(StaticSub.twice(4));
        System.out.println(StaticSubSub.twice(5));
        System.out.println(StaticBase.calls);

        StaticSub.counter += 5;
        StaticSubSub.counter++;
        System.out.println(StaticBase.counter);
        System.out.println(StaticSub.counter == StaticBase.counter);

        System.out.println(TableUser.VALUES[1]);
        System.out.println(TableBase.SIZE);
        TableUser.VALUES[2] = 17;
        System.out.println(Table.VALUES[2]);

        BothAB ab = new BothAB();
        System.out.println(ab.who());
        System.out.println(whoOf(ab));
        Beta beta = ab;
        System.out.println(beta.who());

        BothZE ze = new BothZE();
        System.out.println(ze.who());
        System.out.println(whoOfZeta(ze));

        System.out.println(whoOf(new ClassBeatsDefault()));
        AbstractBeta abstractBeta = new ConcreteBeta();
        System.out.println(abstractBeta.who());

        System.out.println(new UsesMiddleSuper().q());

        AbstractGetter[] getters = {new FiveGetter(), new SevenGetter()};
        int sum = 0;
        for (AbstractGetter g : getters) {
            sum += g.get() + g.twiceGet() + viaAbstract(g);
        }
        System.out.println(sum);
        LoneAbstractGetter lone = new LoneGetter();
        System.out.println(lone.get());

        Marker first = new MarkedThing(4);
        Marker same = new MarkedThing(4);
        Marker plain = new PlainMarked();
        System.out.println(first.toString());
        System.out.println(first.hashCode());
        System.out.println(first.equals(same));
        System.out.println(first.equals(plain));
        System.out.println(plain.equals(plain));
        System.out.println(plain.hashCode() == plain.hashCode());

        System.out.println(new KeepsSecret().reveal());
        MemberResolution outer = new MemberResolution();
        System.out.println(outer.new Inner().viaOuter());
    }
}
