package app.msg;

import java.util.Collections;
import java.util.Enumeration;
import java.util.List;
import java.util.ResourceBundle;

/** Answers a key its getKeys leaves out, and lists a key it does not answer. */
public class Odd extends ResourceBundle {
    @Override
    protected Object handleGetObject(String key) {
        return key.equals("hidden") || key.equals("shown") ? "v-" + key : null;
    }

    @Override
    public Enumeration<String> getKeys() {
        return Collections.enumeration(List.of("shown", "ghost"));
    }
}
