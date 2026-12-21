import java.sql.DriverManager;

/** Missing: {@code java.sql}. */
public class JdbcSql {
    public static void main(String[] args) throws Exception {
        System.out.println(DriverManager.getConnection("jdbc:example:db"));
    }
}
