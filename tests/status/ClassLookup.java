/** A name computed at run time needs the undecided Class.forName behavior. */
public class ClassLookup {
    public static void main(String[] args) throws ClassNotFoundException {
        System.out.println(Class.forName(args[0]));
    }
}
