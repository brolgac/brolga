# Preferences

This library does not have `java.util.prefs.Preferences`.

For application-owned settings, read and write a `Properties` file with `load` and `store`. This changes storage, permissions and cross-process behavior; it does not read an existing Preferences tree.

```java
static void examplePreferences() throws Exception {
    Properties props = new Properties(); props.setProperty("k", "v");
    StringWriter writer = new StringWriter(); props.store(writer, null);
    Properties loaded = new Properties(); loaded.load(new StringReader(writer.toString()));
    System.out.println(loaded.getProperty("k"));
}
```
