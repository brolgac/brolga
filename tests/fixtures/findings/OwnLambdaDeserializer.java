import java.lang.invoke.SerializedLambda;

/** The program wrote this method, so somebody may call it. */
public class OwnLambdaDeserializer {
    static Object $deserializeLambda$(SerializedLambda lambda) {
        return lambda.getImplMethodName();
    }

    public static void main(String[] args) {
        System.out.println("ran");
    }
}
