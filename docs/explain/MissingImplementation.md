# MissingImplementation

A reachable call can select no method body. Check whether the implementation relies on a default method present only in the interface version it compiled against. Supply an implementation of the method; if the current JDK interface provides the missing default method, run the program on a JVM.

For example, a class implementing `I3` without `futureDefault` reaches this finding when `I3.futureDefault` is called.
