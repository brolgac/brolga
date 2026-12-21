// A native method of the program's own, which the JVM would bind through JNI.
public class NativeMethod {
    static native int answer();

    public static void main(String[] args) {
        System.out.println(answer());
    }
}
