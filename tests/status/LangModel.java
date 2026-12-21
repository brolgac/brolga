import javax.lang.model.SourceVersion;

/** Missing: {@code SourceVersion.isIdentifier}. */
public class LangModel {
    public static void main(String[] args) {
        System.out.println(SourceVersion.isIdentifier("name"));
    }
}
