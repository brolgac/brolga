// Each case makes one access the JVM rejects, chosen by the number of arguments. A test marks
// every check in `main` as proven, as a wrong optimizer would, so the trap must abort and name
// the check instead of letting the access run.
public class RemovedCheckTrap {
    static int[] small = {1};
    static Box box;
    static Object[] strings = new String[1];
    static Object wrongType = Integer.valueOf(7);

    static class Box {
        int value;
    }

    public static void main(String[] args) {
        switch (args.length) {
            case 1 -> System.out.println(small[args.length + 4]);
            case 2 -> System.out.println(box.value);
            case 3 -> strings[0] = Integer.valueOf(args.length);
            case 4 -> System.out.println(((String) wrongType).length());
            case 5 -> System.out.println(wrongType instanceof String);
            default -> System.out.println("no access");
        }
    }
}
