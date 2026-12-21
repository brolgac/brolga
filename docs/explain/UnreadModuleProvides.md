# UnreadModuleProvides

A module descriptor lists a service provider that the class path does not list. This module declaration does not register the provider on the class path.

Add the provider to `META-INF/services`, or run the program on the JVM module path.

Class path service loading reads service files. A `provides` clause in `module-info.class` belongs to module path loading.

For example, a module that provides `app.Greeter` with `app.First` produces this warning on the class path when it has no matching service file.
