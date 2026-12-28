# Allocation:Array

A method marked `@NoAllocation` can make a new array.

Make the array once, in a field or before the marked method runs, and reuse it. Note that a builder or a list that grows makes a longer array, and giving it a first capacity does not change what the compiler reports, because it does not prove that it never grows.
