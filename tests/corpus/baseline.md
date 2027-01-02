# Corpus Check Baseline

`brolgac --check` over every manifest unit, against the stdlib (jstdlib and classlib). Classes and methods count program classes only.

## Sources

| Source | Tier | Commit | Java files | Units checked | Classes clean | Methods clean | Findings | Distinct gaps | Missing JDK classes | Missing third-party classes |
| --- | --- | --- | --- | --- | --- | --- | --- | --- | --- | --- |
| avian | easy | 0871979b298a | 12 | 1 / 1 | 25 / 27 | 136 / 138 | 4 | 2 | 0 | 0 |
| benchmarksgame | easy | ec9e74819382 | 7 | 7 / 7 | 16 / 16 | 64 / 64 | 0 | 0 | 0 | 0 |
| are-we-fast-yet | medium | 23a67e76d396 | 79 | 1 / 1 | 92 / 92 | 594 / 594 | 0 | 0 | 0 | 0 |
| j2cl-integration | medium | 6f07f2f11460 | 208 | 1 / 1 | 671 / 671 | 2204 / 2204 | 0 | 0 | 0 | 0 |
| commonmark-java | hard | e3ed39956f03 | 134 | 1 / 1 | 172 / 172 | 904 / 904 | 0 | 0 | 0 | 0 |
| minimal-json | hard | c091e6985620 | 15 | 1 / 1 | 21 / 22 | 289 / 290 | 1 | 1 | 1 | 0 |
| exp4j | hard | 4657309f9cd9 | 19 | 1 / 1 | 58 / 58 | 174 / 174 | 0 | 0 | 0 | 0 |
| snakeyaml-engine | hard | a3c49d95687c | 137 | 1 / 1 | 226 / 226 | 1069 / 1069 | 0 | 0 | 0 | 0 |
| commons-cli | hard | d74613321325 | 36 | 1 / 1 | 46 / 47 | 591 / 593 | 3 | 3 | 0 | 0 |
| jbock | hard | 1ccf59c277d4 | 36 | 1 / 1 | 49 / 49 | 307 / 307 | 0 | 0 | 0 | 0 |
| gson | hard | fcd416909db2 | 85 | 1 / 1 | 175 / 208 | 1155 / 1217 | 116 | 42 | 7 | 0 |
| teavm-classlib | candidate | 96bc6bd76fb9 | 1079 | 1 / 1 | 1337 / 1537 | 11919 / 13129 | 1367 | 377 | 5 | 88 |

## Failures

None.

## Merged Ranked Gaps (Corpus Programs, Top 40)

Across avian, benchmarksgame, are-we-fast-yet, j2cl-integration, commonmark-java, minimal-json, exp4j, snakeyaml-engine, commons-cli, jbock, gson. Ranked by program classes, then sources, methods and occurrences. 44 distinct gaps in all.

| # | Gap | Sources | Classes | Methods | Occurrences |
| --- | --- | --- | --- | --- | --- |
| 1 | `virtual java/lang/reflect/Field.getName()Ljava/lang/String; (missing class)` | 1 | 11 | 11 | 11 |
| 2 | `virtual java/lang/reflect/Method.invoke(Ljava/lang/Object;[Ljava/lang/Object;)Ljava/lang/Object;` | 2 | 9 | 11 | 13 |
| 3 | `static java/lang/Class.forName(Ljava/lang/String;)Ljava/lang/Class;` | 2 | 5 | 5 | 5 |
| 4 | `virtual java/lang/Class.getMethod(Ljava/lang/String;[Ljava/lang/Class;)Ljava/lang/reflect/Method;` | 2 | 4 | 5 | 8 |
| 5 | `virtual java/lang/reflect/Constructor.newInstance([Ljava/lang/Object;)Ljava/lang/Object;` | 2 | 4 | 4 | 4 |
| 6 | `virtual java/lang/reflect/Field.getAnnotation(Ljava/lang/Class;)Ljava/lang/annotation/Annotation; (missing class)` | 1 | 4 | 7 | 8 |
| 7 | `class java/sql/Date` | 1 | 4 | 5 | 5 |
| 8 | `class java/sql/Timestamp` | 1 | 4 | 5 | 5 |
| 9 | `virtual java/lang/reflect/Field.getModifiers()I (missing class)` | 1 | 3 | 4 | 4 |
| 10 | `class java/lang/reflect/Field` | 1 | 3 | 3 | 4 |
| 11 | `virtual java/lang/reflect/InvocationTargetException.getCause()Ljava/lang/Throwable; (missing class)` | 1 | 3 | 3 | 3 |
| 12 | `virtual java/lang/reflect/Field.get(Ljava/lang/Object;)Ljava/lang/Object; (missing class)` | 1 | 3 | 3 | 3 |
| 13 | `virtual java/lang/Class.getDeclaredConstructor([Ljava/lang/Class;)Ljava/lang/reflect/Constructor;` | 1 | 3 | 3 | 3 |
| 14 | `class java/lang/reflect/InvocationTargetException` | 1 | 3 | 3 | 3 |
| 15 | `class java/sql/Time` | 1 | 2 | 3 | 3 |
| 16 | `virtual java/lang/Class.getDeclaredMethod(Ljava/lang/String;[Ljava/lang/Class;)Ljava/lang/reflect/Method;` | 1 | 2 | 2 | 4 |
| 17 | `special java/sql/Date.<init>(J)V (missing class)` | 1 | 2 | 2 | 2 |
| 18 | `special java/sql/Timestamp.<init>(J)V (missing class)` | 1 | 2 | 2 | 2 |
| 19 | `virtual java/lang/reflect/Field.getDeclaringClass()Ljava/lang/Class; (missing class)` | 1 | 2 | 2 | 2 |
| 20 | `virtual java/lang/reflect/Field.getType()Ljava/lang/Class; (missing class)` | 1 | 2 | 2 | 2 |
| 21 | `virtual java/lang/reflect/Field.getGenericType()Ljava/lang/reflect/Type; (missing class)` | 1 | 2 | 2 | 2 |
| 22 | `virtual java/lang/reflect/Constructor.getParameterTypes()[Ljava/lang/Class;` | 1 | 2 | 2 | 2 |
| 23 | `virtual java/lang/Class.getDeclaredFields()[Ljava/lang/reflect/Field;` | 1 | 2 | 2 | 2 |
| 24 | `virtual java/lang/reflect/Method.setAccessible(Z)V` | 1 | 1 | 1 | 3 |
| 25 | `class java/io/ObjectStreamClass` | 1 | 1 | 1 | 2 |
| 26 | `interface java/lang/reflect/Member.getModifiers()I` | 1 | 1 | 1 | 1 |
| 27 | `special java/sql/Time.<init>(J)V (missing class)` | 1 | 1 | 1 | 1 |
| 28 | `static java/lang/reflect/AccessibleObject.setAccessible([Ljava/lang/reflect/AccessibleObject;Z)V` | 1 | 1 | 1 | 1 |
| 29 | `virtual java/lang/reflect/Constructor.getModifiers()I` | 1 | 1 | 1 | 1 |
| 30 | `virtual java/lang/reflect/Field.toString()Ljava/lang/String; (missing class)` | 1 | 1 | 1 | 1 |
| 31 | `virtual java/io/ObjectInputStream.defaultReadObject()V (missing class)` | 1 | 1 | 1 | 1 |
| 32 | `virtual java/lang/reflect/Field.isEnumConstant()Z (missing class)` | 1 | 1 | 1 | 1 |
| 33 | `virtual java/lang/reflect/Field.isSynthetic()Z (missing class)` | 1 | 1 | 1 | 1 |
| 34 | `virtual java/lang/reflect/Method.getParameterTypes()[Ljava/lang/Class;` | 1 | 1 | 1 | 1 |
| 35 | `virtual java/lang/reflect/Field.getAnnotations()[Ljava/lang/annotation/Annotation; (missing class)` | 1 | 1 | 1 | 1 |
| 36 | `virtual java/lang/Class.getDeclaredConstructors()[Ljava/lang/reflect/Constructor;` | 1 | 1 | 1 | 1 |
| 37 | `virtual java/lang/reflect/Method.getAnnotation(Ljava/lang/Class;)Ljava/lang/annotation/Annotation;` | 1 | 1 | 1 | 1 |
| 38 | `virtual java/lang/reflect/Field.set(Ljava/lang/Object;Ljava/lang/Object;)V (missing class)` | 1 | 1 | 1 | 1 |
| 39 | `virtual java/lang/Class.getDeclaredField(Ljava/lang/String;)Ljava/lang/reflect/Field;` | 1 | 1 | 1 | 1 |
| 40 | `virtual java/lang/reflect/Field.setAccessible(Z)V (missing class)` | 1 | 1 | 1 | 1 |

## Merged Missing JDK Classes (Corpus Programs, Top 40)

7 classes in all.

| # | Class | Sources | Classes | Methods |
| --- | --- | --- | --- | --- |
| 1 | `java/lang/reflect/Field` | 1 | 16 | 31 |
| 2 | `java/sql/Date` | 1 | 4 | 5 |
| 3 | `java/sql/Timestamp` | 1 | 4 | 5 |
| 4 | `java/lang/reflect/InvocationTargetException` | 1 | 3 | 3 |
| 5 | `java/io/ObjectInputStream` | 2 | 2 | 2 |
| 6 | `java/sql/Time` | 1 | 2 | 3 |
| 7 | `java/io/ObjectStreamClass` | 1 | 1 | 1 |

## Compiler Gaps (Corpus Programs)

Instructions, bootstraps, constants and handle kinds. Every distinct one is listed.

None.

## Members Not Found on Input Classes (Corpus Programs)

Members called or read on a class that is in the input, outside the JDK, and not found there, so the compiler does not resolve the member the way the JVM does (through superclasses, superinterfaces, or `Object`). Every distinct one is listed.

None.

## Per Source

### avian

| # | Gap | Classes | Methods | Occurrences |
| --- | --- | --- | --- | --- |
| 1 | `virtual java/lang/reflect/Method.invoke(Ljava/lang/Object;[Ljava/lang/Object;)Ljava/lang/Object;` | 2 | 2 | 2 |
| 2 | `virtual java/lang/Class.getMethod(Ljava/lang/String;[Ljava/lang/Class;)Ljava/lang/reflect/Method;` | 2 | 2 | 2 |

### benchmarksgame

No gaps.

### are-we-fast-yet

No gaps.

### j2cl-integration

No gaps.

### commonmark-java

No gaps.

### minimal-json

| # | Gap | Classes | Methods | Occurrences |
| --- | --- | --- | --- | --- |
| 1 | `virtual java/io/ObjectInputStream.defaultReadObject()V (missing class)` | 1 | 1 | 1 |

### exp4j

No gaps.

### snakeyaml-engine

No gaps.

### commons-cli

| # | Gap | Classes | Methods | Occurrences |
| --- | --- | --- | --- | --- |
| 1 | `static java/lang/Class.forName(Ljava/lang/String;)Ljava/lang/Class;` | 1 | 1 | 1 |
| 2 | `virtual java/lang/Class.getConstructor([Ljava/lang/Class;)Ljava/lang/reflect/Constructor;` | 1 | 1 | 1 |
| 3 | `virtual java/lang/reflect/Constructor.newInstance([Ljava/lang/Object;)Ljava/lang/Object;` | 1 | 1 | 1 |

### jbock

No gaps.

### gson

| # | Gap | Classes | Methods | Occurrences |
| --- | --- | --- | --- | --- |
| 1 | `virtual java/lang/reflect/Field.getName()Ljava/lang/String; (missing class)` | 11 | 11 | 11 |
| 2 | `virtual java/lang/reflect/Method.invoke(Ljava/lang/Object;[Ljava/lang/Object;)Ljava/lang/Object;` | 7 | 9 | 11 |
| 3 | `virtual java/lang/reflect/Field.getAnnotation(Ljava/lang/Class;)Ljava/lang/annotation/Annotation; (missing class)` | 4 | 7 | 8 |
| 4 | `class java/sql/Date` | 4 | 5 | 5 |
| 5 | `class java/sql/Timestamp` | 4 | 5 | 5 |
| 6 | `static java/lang/Class.forName(Ljava/lang/String;)Ljava/lang/Class;` | 4 | 4 | 4 |
| 7 | `virtual java/lang/reflect/Field.getModifiers()I (missing class)` | 3 | 4 | 4 |
| 8 | `class java/lang/reflect/Field` | 3 | 3 | 4 |
| 9 | `virtual java/lang/reflect/InvocationTargetException.getCause()Ljava/lang/Throwable; (missing class)` | 3 | 3 | 3 |
| 10 | `virtual java/lang/reflect/Field.get(Ljava/lang/Object;)Ljava/lang/Object; (missing class)` | 3 | 3 | 3 |

### teavm-classlib

| # | Gap | Classes | Methods | Occurrences |
| --- | --- | --- | --- | --- |
| 1 | `virtual org/teavm/interop/Address.add(I)Lorg/teavm/interop/Address; (missing class)` | 14 | 89 | 98 |
| 2 | `static org/teavm/classlib/PlatformDetector.isJavaScript()Z (missing class)` | 14 | 37 | 37 |
| 3 | `static org/teavm/classlib/PlatformDetector.isWebAssemblyGC()Z (missing class)` | 11 | 27 | 27 |
| 4 | `class org/teavm/jso/typedarrays/Int8Array` | 9 | 13 | 14 |
| 5 | `class com/jcraft/jzlib/GZIPException` | 9 | 9 | 9 |
| 6 | `class org/teavm/jso/typedarrays/DataView` | 8 | 14 | 14 |
| 7 | `static org/teavm/classlib/PlatformDetector.isLowLevel()Z (missing class)` | 6 | 21 | 21 |
| 8 | `virtual org/teavm/jso/typedarrays/DataView.getByteLength()I (missing class)` | 6 | 6 | 6 |
| 9 | `interface org/teavm/platform/metadata/ResourceMap.has(Ljava/lang/String;)Z (missing class)` | 5 | 13 | 13 |
| 10 | `static org/teavm/classlib/PlatformDetector.isC()Z (missing class)` | 5 | 11 | 11 |

## Library: teavm-classlib

Classes clean 1337 / 1537, methods clean 11919 / 13129, 1367 findings in 377 distinct gaps.

### Compiler Gaps

None.

### Members Not Found on Input Classes (Top 40)

Members called or read on a class that is in the input, outside the JDK, and not found there, so the compiler does not resolve the member the way the JVM does (through superclasses, superinterfaces, or `Object`). 0 distinct members in all.

None.

### Per Package

Coupling columns count the package's classes that reference each missing third-party package.

| Package | Classes clean | Methods clean | Findings | Compiler findings | Missing JDK classes | `com.jcraft.jzlib` | `org.joda.time` | `org.teavm.backend` | `org.teavm.classlib` | `org.teavm.common` | `org.teavm.dependency` | `org.teavm.extension` | `org.teavm.interop` | `org.teavm.jso` | `org.teavm.model` | `org.teavm.parsing` | `org.teavm.platform` | `org.teavm.runtime` | `org.teavm.vm` |
| --- | --- | --- | --- | --- | --- | --- | --- | --- | --- | --- | --- | --- | --- | --- | --- | --- | --- | --- | --- |
| impl | 12 / 35 | 51 / 172 | 121 | 0 | 0 |  |  | 5 |  |  | 4 | 1 |  |  | 9 |  | 3 |  | 1 |
| impl.console | 6 / 9 | 43 / 47 | 4 | 0 | 0 |  |  |  | 3 |  |  |  |  |  |  |  |  |  |  |
| impl.currency | 3 / 8 | 6 / 27 | 24 | 0 | 3 |  |  |  |  |  |  |  |  |  |  |  | 3 |  |  |
| impl.lambda | 0 / 2 | 0 / 12 | 12 | 0 | 0 |  |  |  |  |  | 1 |  |  |  | 1 |  |  |  |  |
| impl.nio | 0 / 1 | 1 / 2 | 1 | 0 | 0 |  |  |  |  |  |  |  |  |  |  |  |  |  |  |
| impl.record | 0 / 2 | 0 / 13 | 13 | 0 | 0 |  |  |  |  |  | 1 |  |  |  | 1 |  |  |  |  |
| impl.reflection | 0 / 1 | 0 / 27 | 27 | 0 | 0 |  |  |  |  |  |  |  |  |  | 1 |  |  |  |  |
| impl.regex | 4 / 8 | 12 / 38 | 32 | 0 | 0 |  |  |  |  |  |  |  |  |  | 4 |  |  |  |  |
| impl.string | 0 / 4 | 0 / 37 | 37 | 0 | 0 |  |  | 2 |  |  |  |  |  |  | 2 |  |  |  |  |
| impl.text | 10 / 10 | 32 / 32 | 0 | 0 | 0 |  |  |  |  |  |  |  |  |  |  |  |  |  |  |
| impl.tz | 19 / 26 | 168 / 189 | 25 | 0 | 0 |  | 2 | 1 |  |  |  |  |  |  | 1 |  | 3 |  |  |
| impl.unicode | 15 / 35 | 84 / 179 | 99 | 0 | 0 |  |  |  |  | 3 |  |  |  |  |  | 1 | 17 |  |  |
| java.awt | 3 / 3 | 12 / 12 | 0 | 0 | 0 |  |  |  |  |  |  |  |  |  |  |  |  |  |  |
| java.io | 49 / 54 | 537 / 590 | 54 | 0 | 0 |  |  |  |  |  |  |  |  |  |  |  |  | 4 |  |
| java.lang | 88 / 120 | 1062 / 1320 | 345 | 0 | 0 |  |  | 6 | 8 |  | 4 |  | 4 | 2 |  |  | 3 | 7 |  |
| java.lang.annotation | 7 / 7 | 10 / 10 | 0 | 0 | 0 |  |  |  |  |  |  |  |  |  |  |  |  |  |  |
| java.lang.invoke | 10 / 11 | 30 / 31 | 1 | 0 | 1 |  |  |  |  |  |  |  |  |  |  |  |  |  |  |
| java.lang.ref | 4 / 7 | 20 / 34 | 15 | 0 | 0 |  |  |  |  |  |  |  | 1 | 1 |  |  |  | 2 |  |
| java.lang.reflect | 12 / 25 | 71 / 148 | 78 | 0 | 0 |  |  |  |  |  | 1 |  |  |  |  |  |  | 11 |  |
| java.math | 12 / 12 | 286 / 286 | 0 | 0 | 0 |  |  |  |  |  |  |  |  |  |  |  |  |  |  |
| java.net | 14 / 14 | 190 / 190 | 0 | 0 | 0 |  |  |  |  |  |  |  |  |  |  |  |  |  |  |
| java.net.impl | 2 / 3 | 18 / 22 | 4 | 0 | 0 |  |  |  |  |  |  |  | 1 | 1 |  |  |  |  |  |
| java.nio | 41 / 79 | 788 / 1085 | 326 | 0 | 0 |  |  |  | 15 |  |  |  | 15 | 23 |  |  |  |  |  |
| java.nio.channels | 8 / 8 | 3 / 3 | 0 | 0 | 0 |  |  |  |  |  |  |  |  |  |  |  |  |  |  |
| java.nio.charset | 15 / 15 | 97 / 97 | 0 | 0 | 0 |  |  |  |  |  |  |  |  |  |  |  |  |  |  |
| java.nio.charset.impl | 16 / 16 | 57 / 57 | 0 | 0 | 0 |  |  |  |  |  |  |  |  |  |  |  |  |  |  |
| java.nio.file | 31 / 32 | 149 / 150 | 2 | 0 | 1 |  |  |  |  |  |  |  |  |  |  |  |  |  |  |
| java.nio.file.attribute | 3 / 3 | 11 / 11 | 0 | 0 | 0 |  |  |  |  |  |  |  |  |  |  |  |  |  |  |
| java.nio.file.impl | 3 / 8 | 61 / 86 | 25 | 0 | 0 |  |  |  |  |  |  |  |  |  |  |  |  | 5 |  |
| java.nio.file.spi | 1 / 1 | 8 / 8 | 0 | 0 | 0 |  |  |  |  |  |  |  |  |  |  |  |  |  |  |
| java.security | 10 / 11 | 30 / 32 | 2 | 0 | 0 |  |  |  | 1 |  |  |  |  | 1 |  |  |  |  |  |
| java.text | 50 / 53 | 432 / 437 | 14 | 0 | 0 |  |  |  |  |  |  |  |  |  |  |  | 3 |  |  |
| java.util | 255 / 265 | 2641 / 2689 | 56 | 0 | 0 |  |  |  | 2 |  |  |  |  | 4 |  |  | 3 |  |  |
| java.util.concurrent | 30 / 32 | 239 / 250 | 12 | 0 | 0 |  |  |  |  |  |  |  |  |  |  |  |  | 2 |  |
| java.util.concurrent.atomic | 14 / 14 | 148 / 148 | 0 | 0 | 0 |  |  |  |  |  |  |  |  |  |  |  |  |  |  |
| java.util.function | 43 / 43 | 75 / 75 | 0 | 0 | 0 |  |  |  |  |  |  |  |  |  |  |  |  |  |  |
| java.util.jar | 13 / 13 | 100 / 100 | 0 | 0 | 0 |  |  |  |  |  |  |  |  |  |  |  |  |  |  |
| java.util.logging | 3 / 5 | 67 / 69 | 2 | 0 | 0 |  |  |  | 1 |  |  |  |  |  |  |  |  |  |  |
| java.util.random | 1 / 1 | 31 / 31 | 0 | 0 | 0 |  |  |  |  |  |  |  |  |  |  |  |  |  |  |
| java.util.regex | 176 / 176 | 906 / 906 | 0 | 0 | 0 |  |  |  |  |  |  |  |  |  |  |  |  |  |  |
| java.util.stream | 19 / 19 | 169 / 169 | 0 | 0 | 0 |  |  |  |  |  |  |  |  |  |  |  |  |  |  |
| java.util.stream.doubleimpl | 36 / 36 | 177 / 177 | 0 | 0 | 0 |  |  |  |  |  |  |  |  |  |  |  |  |  |  |
| java.util.stream.impl | 44 / 44 | 216 / 216 | 0 | 0 | 0 |  |  |  |  |  |  |  |  |  |  |  |  |  |  |
| java.util.stream.intimpl | 43 / 43 | 207 / 207 | 0 | 0 | 0 |  |  |  |  |  |  |  |  |  |  |  |  |  |  |
| java.util.stream.longimpl | 38 / 38 | 185 / 185 | 0 | 0 | 0 |  |  |  |  |  |  |  |  |  |  |  |  |  |  |
| java.util.zip | 11 / 22 | 145 / 179 | 36 | 0 | 0 | 11 |  |  |  |  |  |  |  |  |  |  |  |  |  |
| org.threeten.bp | 44 / 44 | 970 / 970 | 0 | 0 | 0 |  |  |  |  |  |  |  |  |  |  |  |  |  |  |
| org.threeten.bp.chrono | 37 / 37 | 691 / 691 | 0 | 0 | 0 |  |  |  |  |  |  |  |  |  |  |  |  |  |  |
| org.threeten.bp.format | 42 / 42 | 351 / 351 | 0 | 0 | 0 |  |  |  |  |  |  |  |  |  |  |  |  |  |  |
| org.threeten.bp.temporal | 31 / 31 | 232 / 232 | 0 | 0 | 0 |  |  |  |  |  |  |  |  |  |  |  |  |  |  |
| org.threeten.bp.zone | 9 / 9 | 100 / 100 | 0 | 0 | 0 |  |  |  |  |  |  |  |  |  |  |  |  |  |  |

### Ranked Gaps (Top 40)

| # | Gap | Classes | Methods | Occurrences |
| --- | --- | --- | --- | --- |
| 1 | `virtual org/teavm/interop/Address.add(I)Lorg/teavm/interop/Address; (missing class)` | 14 | 89 | 98 |
| 2 | `static org/teavm/classlib/PlatformDetector.isJavaScript()Z (missing class)` | 14 | 37 | 37 |
| 3 | `static org/teavm/classlib/PlatformDetector.isWebAssemblyGC()Z (missing class)` | 11 | 27 | 27 |
| 4 | `class org/teavm/jso/typedarrays/Int8Array` | 9 | 13 | 14 |
| 5 | `class com/jcraft/jzlib/GZIPException` | 9 | 9 | 9 |
| 6 | `class org/teavm/jso/typedarrays/DataView` | 8 | 14 | 14 |
| 7 | `static org/teavm/classlib/PlatformDetector.isLowLevel()Z (missing class)` | 6 | 21 | 21 |
| 8 | `virtual org/teavm/jso/typedarrays/DataView.getByteLength()I (missing class)` | 6 | 6 | 6 |
| 9 | `interface org/teavm/platform/metadata/ResourceMap.has(Ljava/lang/String;)Z (missing class)` | 5 | 13 | 13 |
| 10 | `static org/teavm/classlib/PlatformDetector.isC()Z (missing class)` | 5 | 11 | 11 |
| 11 | `interface org/teavm/runtime/fs/VirtualFile.isFile()Z (missing class)` | 5 | 6 | 6 |
| 12 | `class org/teavm/jso/typedarrays/BigInt64Array` | 4 | 7 | 7 |
| 13 | `class org/teavm/jso/typedarrays/Float32Array` | 4 | 7 | 7 |
| 14 | `class org/teavm/jso/typedarrays/Float64Array` | 4 | 7 | 7 |
| 15 | `class org/teavm/jso/typedarrays/Int16Array` | 4 | 7 | 7 |
| 16 | `class org/teavm/jso/typedarrays/Int32Array` | 4 | 7 | 7 |
| 17 | `class org/teavm/jso/typedarrays/Uint16Array` | 4 | 7 | 7 |
| 18 | `interface org/teavm/platform/metadata/StringResource.getValue()Ljava/lang/String; (missing class)` | 3 | 7 | 7 |
| 19 | `interface org/teavm/runtime/fs/VirtualFile.isDirectory()Z (missing class)` | 3 | 6 | 6 |
| 20 | `missing class org/teavm/platform/metadata/MetadataGenerator, the superinterface of org/teavm/classlib/impl/WeekMetadataGenerator` | 3 | 6 | 6 |
| 21 | `missing class org/teavm/platform/metadata/MetadataGenerator, the superinterface of org/teavm/classlib/impl/unicode/LocaleMetadataGenerator` | 3 | 6 | 6 |
| 22 | `virtual org/teavm/runtime/reflect/MethodInfo.modifiers()I (missing class)` | 3 | 5 | 5 |
| 23 | `interface org/teavm/interop/AsyncCallback.complete(Ljava/lang/Object;)V (missing class)` | 3 | 4 | 5 |
| 24 | `static org/teavm/runtime/fs/VirtualFileSystemProvider.getInstance()Lorg/teavm/runtime/fs/VirtualFileSystem; (missing class)` | 3 | 3 | 3 |
| 25 | `class org/teavm/interop/AsyncCallback` | 3 | 3 | 3 |
| 26 | `native method org/teavm/classlib/java/lang/TThrowable.getCause()Lorg/teavm/classlib/java/lang/TThrowable;` | 3 | 3 | 3 |
| 27 | `missing class org/teavm/model/ClassHolderTransformer, the superinterface of org/teavm/classlib/impl/regex/PatternCompileTransformer` | 2 | 19 | 19 |
| 28 | `interface org/teavm/runtime/fs/VirtualFileSystem.isWindows()Z (missing class)` | 2 | 13 | 13 |
| 29 | `interface org/teavm/runtime/fs/VirtualFileSystem.getFile(Ljava/lang/String;)Lorg/teavm/runtime/fs/VirtualFile; (missing class)` | 2 | 11 | 11 |
| 30 | `missing class org/teavm/runtime/EventQueue$Event, the superinterface of org/teavm/classlib/java/lang/ref/TReferenceQueue$RemoveCallback` | 2 | 10 | 10 |
| 31 | `native method org/teavm/classlib/java/lang/TDouble.isNaN(D)Z` | 2 | 9 | 9 |
| 32 | `virtual org/teavm/runtime/reflect/ClassInfo.modifiers()I (missing class)` | 2 | 8 | 8 |
| 33 | `missing class org/teavm/runtime/EventQueue$Event, the superinterface of org/teavm/classlib/java/lang/TObject$NotifyListener` | 2 | 8 | 8 |
| 34 | `missing class org/teavm/runtime/EventQueue$Event, the superinterface of org/teavm/classlib/java/util/concurrent/TArrayBlockingQueue$WaitHandler` | 2 | 7 | 8 |
| 35 | `native method org/teavm/classlib/java/lang/TFloat.isNaN(F)Z` | 2 | 7 | 7 |
| 36 | `virtual org/teavm/jso/typedarrays/DataView.setUint16(IIZ)V (missing class)` | 2 | 6 | 6 |
| 37 | `missing class org/teavm/platform/metadata/MetadataGenerator, the superinterface of org/teavm/classlib/impl/tz/TimeZoneGenerator` | 2 | 6 | 6 |
| 38 | `virtual org/teavm/runtime/reflect/ClassInfo.itemType()Lorg/teavm/runtime/reflect/ClassInfo; (missing class)` | 2 | 5 | 5 |
| 39 | `virtual org/teavm/runtime/reflect/MethodInfo.reflection()Lorg/teavm/runtime/reflect/MethodReflectionInfo; (missing class)` | 2 | 5 | 5 |
| 40 | `virtual org/teavm/jso/typedarrays/DataView.setFloat64(IDZ)V (missing class)` | 2 | 5 | 5 |

### Missing JDK Classes (Top 40)

| # | Class | Classes | Methods |
| --- | --- | --- | --- |
| 1 | `org/w3c/dom/Element` | 2 | 2 |
| 2 | `org/w3c/dom/NodeList` | 1 | 3 |
| 3 | `java/lang/invoke/MethodHandleInfo` | 1 | 1 |
| 4 | `java/nio/file/ProviderNotFoundException` | 1 | 1 |
| 5 | `org/w3c/dom/Node` | 1 | 1 |

### Missing Third-Party Classes by Package

| Package | Missing classes | Referencing class count (summed) |
| --- | --- | --- |
| `com.jcraft.jzlib` | 5 | 13 |
| `org.joda.time` | 3 | 3 |
| `org.teavm.backend` | 7 | 14 |
| `org.teavm.classlib` | 2 | 30 |
| `org.teavm.common` | 6 | 6 |
| `org.teavm.dependency` | 3 | 11 |
| `org.teavm.extension` | 1 | 1 |
| `org.teavm.interop` | 2 | 21 |
| `org.teavm.jso` | 17 | 55 |
| `org.teavm.model` | 14 | 29 |
| `org.teavm.parsing` | 1 | 1 |
| `org.teavm.platform` | 7 | 40 |
| `org.teavm.runtime` | 19 | 46 |
| `org.teavm.vm` | 1 | 1 |
