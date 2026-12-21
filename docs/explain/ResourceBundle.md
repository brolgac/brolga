# ResourceBundle

This library has class-path bundles but lacks `ResourceBundle.getBundle` overloads that take a `Module`.

If the bundle lives on the class path, use a directly written base name as below. The compiler embeds matching properties files and bundle classes for that name. A base name built at run time finds only properties embedded for another reason, never bundle classes; `--resources=all` embeds ordinary properties files but still cannot select bundle classes by a dynamic name. Module-scoped lookup searches elsewhere and needs a JVM.


```java
System.out.println("words de_AT: " + ResourceBundle.getBundle("lib.words", Locale.of("de", "AT")).getString("w"));
```
