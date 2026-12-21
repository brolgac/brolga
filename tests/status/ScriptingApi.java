import javax.script.ScriptEngineManager;

/** Missing: {@code javax.script} and JShell. */
public class ScriptingApi {
    public static void main(String[] args) {
        System.out.println(new ScriptEngineManager().getEngineFactories().size());
    }
}
