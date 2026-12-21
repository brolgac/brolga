# LambdaImplementationMismatch

A lambda call site names an implementation method using the wrong kind of method reference.

Recompile the lambda and the class that supplies its method together.

The call site records whether the method is static, an instance method or a constructor. A changed class may no longer agree.

For example, a constructor reference to `K8` cannot link after `K8` becomes an interface.
