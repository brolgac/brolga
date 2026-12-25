import java.lang.reflect.GenericDeclaration;

public class GenericSignatures {
    public static void main(String[] args) {
        GenericDeclaration declaration = GenericSignatures.class;
        System.out.println(declaration.getTypeParameters().length);
    }
}
