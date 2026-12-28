package java.net;

/**
 * The handler of {@code resource:} addresses, which name files the compiler embedded. It is not in
 * {@link UrlHandlers}, so that a program that only looks resources up links no other handler.
 */
final class ResourceHandler extends URLStreamHandler {
    static final ResourceHandler INSTANCE = new ResourceHandler();

    private ResourceHandler() {
    }

    @Override
    protected URLConnection openConnection(URL u) {
        return new ResourceUrlConnection(u);
    }
}
