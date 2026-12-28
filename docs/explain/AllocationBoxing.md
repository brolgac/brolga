# Allocation:Boxing

A method marked `@NoAllocation` turns a primitive into an object, such as an `int` into an `Integer`. A value outside the small range that is cached is a new object.

Keep the value in a primitive. Use arrays or your own classes with primitive fields where a collection would box.
