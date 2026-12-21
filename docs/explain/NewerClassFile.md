# NewerClassFile

A class file targets a Java release newer than 25, as can happen when a dependency was built with a later compiler. Recompile it for Java 25, or use a library build that targets Java 25. The compiler reads Java 25 class files and cannot interpret later versions.
