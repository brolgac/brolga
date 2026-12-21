package org.jspecify.annotations;

import java.lang.annotation.ElementType;
import java.lang.annotation.Target;

/** Empty marker so corpus tests compile with javac. It has no meaning on the JVM. */
@Target(ElementType.TYPE_USE)
public @interface Nullable {}
