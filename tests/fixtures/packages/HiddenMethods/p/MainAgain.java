package p;

import q.Other;

/** The same with a third class, so that objects of two classes exist. */
public class MainAgain {
    static int again(Again a) { return ((Base) a).first() * 10_000 + ((Other) a).first() * 100 + a.first(); }
    static int inherited(Again a) { return a.second() * 100 + ((Base) a).second(); }

    public static void main(String[] args) {
        Main.main(args);
        Again again = new Again();
        System.out.println(again(again) + " " + inherited(again) + " " + Main.baseFirst(again) + " " + Main.otherFirst(again) + " " + Main.copied(again, 2));
    }
}
