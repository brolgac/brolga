# Allocation:Lambda

A method marked `@NoAllocation` makes a lambda or method reference that holds a value: a local variable, a parameter or `this`. That is a new object each time.

A lambda that holds nothing is one object made once, and it is allowed. Keep the lambda in a field, or pass the values as arguments of the lambda.
