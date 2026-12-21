# LambdaParameterCount

A lambda call site disagrees about how many parameters its target takes.

Recompile the caller and target together.

The call site stores method types from compilation. A changed functional interface or implementation can leave their parameter counts inconsistent.

For example, a one-argument lambda site edited to use a two-argument implementation method produces this finding.
