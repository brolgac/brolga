// The tests remove the class files whose names start with `Gone`. The program names types it
// does not contain, and nothing it runs tests a value against one, so it builds and runs.
import java.awt.event.ActionEvent;
import java.awt.event.ActionListener;

public class AbsentTypeUses {
    static ActionListener listener;
    static ActionListener[] listeners;
    static Gone gone;
    static Gone[] goneArray;

    static ActionListener pass(ActionListener a) {
        return a;
    }

    static Gone keep(Gone g) {
        gone = g;
        return gone;
    }

    public static void main(String[] args) {
        Heard heard = new Heard();
        listener = pass(heard);
        System.out.println(listener == heard);
        System.out.println(listeners == null);
        heard.actionPerformed(null);
        heard.actionPerformed(null);
        System.out.println(heard.count);
        System.out.println(keep(null) == null);
        System.out.println(goneArray == null);

        Object o = heard;
        System.out.println(o instanceof Heard);
        System.out.println(o instanceof Runnable);
        System.out.println(((Heard) o).count);
    }

    static boolean neverCalled(Object o) {
        return o instanceof ActionListener || o instanceof Gone;
    }
}

class Heard implements ActionListener {
    int count;

    @Override
    public void actionPerformed(ActionEvent e) {
        count++;
    }
}

class Gone {}
