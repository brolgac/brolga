# CustomSelectorProvider

The program asks for a selector provider of its own. brolga has only its built-in one.

To fix it, remove the service file `META-INF/services/java.nio.channels.spi.SelectorProvider`, or the code that sets the property `java.nio.channels.spi.SelectorProvider`. If the program needs its own provider, run it on a JVM.

There are two ways to ask for one:

- **A service file.** Listing a provider there produces a warning. If the program also opens a channel or a selector, the build fails, because a JVM would use the listed provider there.
- **The system property.** Setting it in the program produces a warning. If it is set when the first channel or selector is opened, that call throws a `ServiceConfigurationError`.

For example, a service file listing a provider produces a warning.
