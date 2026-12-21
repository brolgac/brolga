// The tests remove the class files whose names start with `Gone`. Nothing uses the classes
// that had them as supertypes, so the program builds and runs.
import java.awt.event.ActionEvent;
import java.awt.event.ActionListener;
import java.util.ArrayList;
import java.util.List;

public class UnusedOrphanClasses {
    public static void main(String[] args) {
        Object plain = new Object();
        Object base = new Base();
        System.out.println(plain instanceof Base);
        System.out.println(base instanceof Base);
        System.out.println(plain instanceof Base[]);
        System.out.println(new Base[1] instanceof Base[]);

        // This class library has no `ActionListener`. The class that implements it is whole
        // without it.
        Counter counter = new Counter();
        counter.actionPerformed(null);
        counter.actionPerformed(null);
        System.out.println(counter.count);
        Object o = counter;
        System.out.println(o instanceof Counter);
        System.out.println(plain instanceof Counter);
        System.out.println(((Counter) o).count);
        Counter[] counters = {counter, new Louder()};
        List<Counter> list = new ArrayList<>(List.of(counters));
        for (Counter c : list) {
            c.actionPerformed(null);
            System.out.println(c.getClass().getName() + " " + c.count);
        }
        System.out.println(o instanceof Runnable);

        // The same holds for the Java SE interfaces outside `java.*` and `javax.*`.
        Handler handler = new Handler();
        handler.handleEvent(null);
        handler.warning(null);
        handler.fatalError(null);
        Object h = handler;
        System.out.println(h instanceof Handler);
        System.out.println(plain instanceof Handler);
        System.out.println(((Handler) h).count);
    }
}

class Base {}

class Counter implements ActionListener {
    int count;

    @Override
    public void actionPerformed(ActionEvent e) {
        count++;
    }
}

class Louder extends Counter {
    @Override
    public void actionPerformed(ActionEvent e) {
        count += 10;
    }
}

class Handler implements org.w3c.dom.events.EventListener, org.xml.sax.ErrorHandler {
    int count;

    @Override
    public void handleEvent(org.w3c.dom.events.Event e) {
        count++;
    }

    @Override
    public void warning(org.xml.sax.SAXParseException e) {
        count += 10;
    }

    @Override
    public void error(org.xml.sax.SAXParseException e) {
        count += 100;
    }

    @Override
    public void fatalError(org.xml.sax.SAXParseException e) {
        count += 1000;
    }
}

class Gone {}

interface GoneMarker {}

class GoneFailure extends RuntimeException {}

class Orphan extends Gone {
    static {
        System.out.println("never");
    }

    int size;

    boolean same(Object o) {
        return o instanceof Orphan other && other.size == size;
    }
}

class Grandchild extends Orphan {}

class Implementer extends Base implements GoneMarker {
    static Implementer[] many() {
        return new Implementer[] {new Implementer()};
    }
}

interface Narrow extends GoneMarker {
    default Object self() {
        return (Narrow) this;
    }
}

class OrphanFailure extends GoneFailure {}
