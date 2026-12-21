# AbstractLibraryClass

The bytecode tries to instantiate a JDK library class that is abstract here. Check the declaration used at compile time, including any patched library, then use a concrete type supported here or run on a JVM whose library supplies the concrete declaration.

For example, `new java.time.zone.ZoneRules()` compiled against a patched concrete declaration reports this finding when the supplied library declares it abstract.
