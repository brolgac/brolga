package javax.net.ssl;

/** The parameters of a connection, of which the protocols can be set here. */
public class SSLParameters {
    private String[] protocols;

    public SSLParameters() {}

    public String[] getProtocols() {
        return protocols == null ? null : protocols.clone();
    }

    public void setProtocols(String[] protocols) {
        this.protocols = protocols == null ? null : protocols.clone();
    }
}
