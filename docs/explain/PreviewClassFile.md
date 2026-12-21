# PreviewClassFile

A class was compiled with Java preview features enabled. This build refuses it.

Recompile without `--enable-preview` using supported Java 25 features.

Preview class files can give existing bytecodes a new meaning, so silently compiling them could change the program.

For example, `javac --enable-preview --release 25 Preview.java` produces a preview class file when the source uses a Java 25 preview feature.
