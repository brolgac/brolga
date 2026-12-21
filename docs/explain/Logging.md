# Logging

This library has basic `Logger` and handlers but lacks resource-bundle binding methods.

For string messages, `System.getLogger(name, bundle)` preserves bundle lookup when a handler formats the record. This is a different logger API from `java.util.logging.Logger` and its missing binding methods. If you only need translated text, pass `bundle.getString(key)` to `Logger.info`, but that throws for a missing key where deferred formatter lookup can retain the key. Use a JVM when code requires bundle binding on `java.util.logging.Logger` itself.

```java
static void exampleLogging() throws Exception {
    ResourceBundle messages = new Messages();
    Logger translated = Logger.getLogger("translated");
    translated.setUseParentHandlers(false);
    Handler capture = new Handler() {
        public void publish(LogRecord record) { System.out.println(new SimpleFormatter().formatMessage(record)); }
        public void flush() {}
        public void close() {}
    };
    translated.addHandler(capture);
    translated.info(messages.getString("hello"));
    System.getLogger("translated", messages).log(System.Logger.Level.INFO, "hello");
    translated.removeHandler(capture);
}
```

The `Messages` helper is in the [shared fixture](../../tests/fixtures/ExplanationReplacements.java).
