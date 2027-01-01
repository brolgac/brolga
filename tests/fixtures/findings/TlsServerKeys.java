import com.sun.net.httpserver.HttpsConfigurator;
import com.sun.net.httpserver.HttpsServer;
import java.security.KeyStore;
import java.security.Provider;
import java.security.Security;
import javax.net.ssl.KeyManagerFactory;
import javax.net.ssl.SSLContext;
import javax.net.ssl.SSLContextSpi;
import javax.net.ssl.SSLParameters;
import javax.net.ssl.SSLServerSocketFactory;

/**
 * Each way to give a TLS server a key, another context or other cipher suites by parameters, and
 * the other TLS server. The class library has none of them.
 */
public class TlsServerKeys {
    static final class Own extends SSLContext {
        Own() {
            super(null, null, null);
        }
    }

    public static void main(String[] args) throws Exception {
        SSLContext context = SSLContext.getInstance("TLS");
        context.init(null, null, null);
        SSLContext.setDefault(context);
        System.out.println(KeyManagerFactory.getInstance("SunX509"));
        System.out.println(KeyStore.getInstance("PKCS12"));
        System.out.println(Security.addProvider((Provider) null));
        System.out.println(Security.insertProviderAt((Provider) null, 1));
        System.out.println((SSLContextSpi) null);
        new SSLParameters().setCipherSuites(new String[0]);
        System.out.println(context.createSSLEngine());
        System.out.println(context.getServerSocketFactory());
        System.out.println(SSLServerSocketFactory.getDefault());
        new HttpsConfigurator(new Own());
        HttpsServer.create();
    }
}
