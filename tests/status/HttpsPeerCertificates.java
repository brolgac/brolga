import java.net.http.HttpResponse;

public class HttpsPeerCertificates {
    static Object peer(HttpResponse<?> answer) throws Exception {
        return answer.sslSession().orElseThrow().getPeerCertificates();
    }

    public static void main(String[] args) throws Exception {
        System.out.println(peer(null));
    }
}
