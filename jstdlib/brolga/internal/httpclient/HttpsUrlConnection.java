package brolga.internal.httpclient;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.Authenticator;
import java.net.ProtocolException;
import java.net.Proxy;
import java.net.URL;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import javax.net.ssl.HttpsURLConnection;
import javax.net.ssl.SSLSession;

/**
 * The connection of an {@code https} URL. It has one parent, {@code HttpsURLConnection}, so the
 * protocol is that of a {@link UrlHttpConnection} it holds, to which each call goes.
 */
public final class HttpsUrlConnection extends HttpsURLConnection {
    private final UrlHttpConnection to;

    public HttpsUrlConnection(URL url, Proxy proxy) {
        super(url);
        to = new UrlHttpConnection(url, proxy, this);
    }

    @Override
    public String getCipherSuite() {
        return to.session().getCipherSuite();
    }

    @Override
    public Optional<SSLSession> getSSLSession() {
        return Optional.of(to.session());
    }

    @Override
    public void connect() throws IOException {
        to.connect();
    }

    @Override
    public void disconnect() {
        to.disconnect();
    }

    @Override
    public boolean usingProxy() {
        return to.usingProxy();
    }

    @Override
    public void setAuthenticator(Authenticator authenticator) {
        to.setAuthenticator(authenticator);
    }

    @Override
    public URL getURL() {
        return to.getURL();
    }

    @Override
    public InputStream getInputStream() throws IOException {
        return to.getInputStream();
    }

    @Override
    public OutputStream getOutputStream() throws IOException {
        return to.getOutputStream();
    }

    @Override
    public InputStream getErrorStream() {
        return to.getErrorStream();
    }

    @Override
    public int getResponseCode() throws IOException {
        return to.getResponseCode();
    }

    @Override
    public String getResponseMessage() throws IOException {
        return to.getResponseMessage();
    }

    @Override
    public String getHeaderField(String name) {
        return to.getHeaderField(name);
    }

    @Override
    public String getHeaderField(int n) {
        return to.getHeaderField(n);
    }

    @Override
    public String getHeaderFieldKey(int n) {
        return to.getHeaderFieldKey(n);
    }

    @Override
    public Map<String, List<String>> getHeaderFields() {
        return to.getHeaderFields();
    }

    @Override
    public void setRequestProperty(String key, String value) {
        to.setRequestProperty(key, value);
    }

    @Override
    public void addRequestProperty(String key, String value) {
        to.addRequestProperty(key, value);
    }

    @Override
    public String getRequestProperty(String key) {
        return to.getRequestProperty(key);
    }

    @Override
    public Map<String, List<String>> getRequestProperties() {
        return to.getRequestProperties();
    }

    @Override
    public void setRequestMethod(String method) throws ProtocolException {
        to.setRequestMethod(method);
    }

    @Override
    public String getRequestMethod() {
        return to.getRequestMethod();
    }

    @Override
    public void setInstanceFollowRedirects(boolean follow) {
        to.setInstanceFollowRedirects(follow);
    }

    @Override
    public boolean getInstanceFollowRedirects() {
        return to.getInstanceFollowRedirects();
    }

    @Override
    public void setChunkedStreamingMode(int length) {
        to.setChunkedStreamingMode(length);
    }

    @Override
    public void setFixedLengthStreamingMode(int length) {
        to.setFixedLengthStreamingMode(length);
    }

    @Override
    public void setFixedLengthStreamingMode(long length) {
        to.setFixedLengthStreamingMode(length);
    }

    @Override
    public void setConnectTimeout(int timeout) {
        to.setConnectTimeout(timeout);
    }

    @Override
    public int getConnectTimeout() {
        return to.getConnectTimeout();
    }

    @Override
    public void setReadTimeout(int timeout) {
        to.setReadTimeout(timeout);
    }

    @Override
    public int getReadTimeout() {
        return to.getReadTimeout();
    }

    @Override
    public void setDoInput(boolean input) {
        to.setDoInput(input);
    }

    @Override
    public boolean getDoInput() {
        return to.getDoInput();
    }

    @Override
    public void setDoOutput(boolean output) {
        to.setDoOutput(output);
    }

    @Override
    public boolean getDoOutput() {
        return to.getDoOutput();
    }

    @Override
    public void setAllowUserInteraction(boolean allow) {
        to.setAllowUserInteraction(allow);
    }

    @Override
    public boolean getAllowUserInteraction() {
        return to.getAllowUserInteraction();
    }

    @Override
    public void setUseCaches(boolean use) {
        to.setUseCaches(use);
    }

    @Override
    public boolean getUseCaches() {
        return to.getUseCaches();
    }

    @Override
    public void setIfModifiedSince(long time) {
        to.setIfModifiedSince(time);
    }

    @Override
    public long getIfModifiedSince() {
        return to.getIfModifiedSince();
    }
}
