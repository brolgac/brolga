# Allocation:Varargs

A method marked `@NoAllocation` calls a method declared with `...`. Java puts the arguments in a new array at each call.

Declare an overload that takes the arguments one by one, or make the array once and pass it.
