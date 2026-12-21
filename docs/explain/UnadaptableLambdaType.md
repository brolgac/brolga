# UnadaptableLambdaType

A lambda call site has parameter or return types that do not fit together. The JVM would reject the call site when it links.

Recompile the caller and the functional interface together so their signatures agree.

A class file fixes the lambda target at compile time. If a dependency changes that target later, the stored method types can disagree.

For example, a lambda site edited to pass `Boolean` to an implementation taking `Number` produces this finding.
