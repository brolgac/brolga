# NativeMethod

This compiler cannot call a program’s JNI `native` method.

Write the method in Java when the work is expressible there. For actual native calls, use the planned foreign function API when it arrives, or run on a JVM with the native library.

https://github.com/brolgac/brolga/blob/main/docs/decisions/0092-jni-is-not-planned-and-new-jdk-mechanisms-win.md
