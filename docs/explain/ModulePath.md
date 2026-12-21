# ModulePath

This compiler has no module path or `Class.getModule`.

If you only need classes and resources, build the modular JAR on the class path. Its `module-info` service declarations will not register providers; add `META-INF/services` entries when those providers are needed. Module queries still require a JVM.


```java
for (Greeter g : ServiceLoader.load(Greeter.class)) System.out.println(g);
```
