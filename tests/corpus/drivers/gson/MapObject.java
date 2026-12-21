// Calls new Gson().toJson on a small object; object mapping reads fields by reflection.

import com.google.gson.Gson;

public final class MapObject {
    static final class Item {
        final String name;
        final int count;

        Item(String name, int count) {
            this.name = name;
            this.count = count;
        }
    }

    public static void main(String[] args) {
        System.out.println(new Gson().toJson(new Item("widget", 3)));
    }
}
