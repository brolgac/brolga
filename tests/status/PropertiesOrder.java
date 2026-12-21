import java.util.Properties;

/** The order in which Properties hands out its keys. */
public class PropertiesOrder {
    public static void main(String[] args) {
        Properties properties = new Properties();
        for (String key : "pear fig apple plum cherry lime date".split(" ")) {
            properties.setProperty(key, "1");
        }
        System.out.println(properties);
    }
}
