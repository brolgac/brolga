# ListedLoggerFinder

The class path lists a custom `System.LoggerFinder`, but this build cannot use it.

Remove that provider if the program does not need it, or use a JVM for its custom logger behavior.

The JDK obtains system loggers through the listed provider. Ignoring it would change which logger the program gets.

For example, `System.getLogger("direct")` with a listed `LoggerFinder` produces this finding.
