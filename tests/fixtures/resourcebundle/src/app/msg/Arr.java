package app.msg;

import java.util.ListResourceBundle;

public class Arr extends ListResourceBundle {
    @Override
    protected Object[][] getContents() {
        return new Object[][] {{"list", new String[] {"a", "b"}}, {"n", Integer.valueOf(7)}};
    }
}
