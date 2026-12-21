package com.google.errorprone.annotations;

/** Empty marker so Gson compiles without error_prone_annotations on the run class path. */
public @interface InlineMe {
    String replacement();

    String[] imports() default {};
}
