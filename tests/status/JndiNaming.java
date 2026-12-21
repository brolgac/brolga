import javax.naming.InitialContext;

/** Missing: JNDI ({@code javax.naming} contexts and LDAP names). */
public class JndiNaming {
    public static void main(String[] args) throws Exception {
        new InitialContext().close();
    }
}
