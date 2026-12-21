# LoggingConfiguration

This library has basic loggers but no `LogManager` or `FileHandler`.

For console output, attach a `ConsoleHandler` to a `Logger`; disable parent handlers if their output would duplicate yours. For ordinary file output, construct a `StreamHandler` with `Files.newOutputStream(path)` and a `SimpleFormatter`, then close the handler to flush and close the stream. A no-argument `StreamHandler` has no output stream. Configuration files and rotating `FileHandler` still need a JVM.

```java
static void exampleLoggingConfiguration() throws Exception {
    Logger logger = Logger.getLogger("explain");
    logger.setUseParentHandlers(false);
    Handler console = new ConsoleHandler();
    logger.addHandler(console);
    logger.removeHandler(console);
    console.close();
    Path log = Files.createTempFile("explain-log", ".txt");
    try {
        Handler file = new StreamHandler(Files.newOutputStream(log), new SimpleFormatter());
        logger.addHandler(file);
        logger.info("written");
        logger.removeHandler(file);
        file.close();
        System.out.println(Files.readString(log).contains("written"));
    } finally { Files.deleteIfExists(log); }
}
```
