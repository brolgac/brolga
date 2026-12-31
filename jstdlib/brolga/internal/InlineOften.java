package brolga.internal;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * Asks for what {@link Inline} does, only at calls that run often: those in a loop of the program,
 * and those in methods that such a loop reaches. It is for methods that gain much from what their
 * caller knows, such as the class of a key, and that have too many callers to be copied into all.
 */
@Retention(RetentionPolicy.CLASS)
@Target(ElementType.METHOD)
public @interface InlineOften {}
