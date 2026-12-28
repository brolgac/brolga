package brolga.contract;

import java.lang.annotation.Documented;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * Says that a method and everything it calls put nothing on the Java heap. A brolgac build fails
 * when the method can allocate; on a JVM the annotation does nothing.
 *
 * <p>A call that ends with an exception does not count: neither the exception and its message, nor
 * what a {@code finally} block makes on the way out. An exception that is caught inside counts,
 * except for the ones the virtual machine throws when heap or stack runs out. What a thread
 * started by the method allocates does not count, and neither does memory that C code or the
 * runtime takes for itself. A string constant that is used for the first time does not count
 * either. The mark is not inherited by overriding methods.
 */
@Documented
@Retention(RetentionPolicy.CLASS)
@Target({ElementType.METHOD, ElementType.CONSTRUCTOR})
public @interface NoAllocation {}
