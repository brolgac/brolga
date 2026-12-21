# LambdaNonInterface

A lambda call site names a class where its result or marker type must be an interface.

Recompile the caller and the type it names together.

The lambda factory implements interfaces. A type that changed from an interface to a class cannot serve that role.

For example, a lambda site edited to name `java.lang.String` as a marker interface produces this finding.
