# WrongSupertype

A class file names an interface as a superclass, or a class as an interface.

Recompile the related classes together so their declarations agree.

This can happen when a dependency changes between compilation and the build. A JVM also refuses to load the mismatched class.

For example, code compiled when `Base` was a class cannot use a newer `Base` that is an interface in its superclass position.
