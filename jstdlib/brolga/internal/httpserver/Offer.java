package brolga.internal.httpserver;

/** What a server would take on a connection. With neither version it closes without a word. */
record Offer(boolean tls13, boolean tls12, boolean ssl2Hello) {}
