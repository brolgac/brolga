# Allocation:ClassInitialization

A method marked `@NoAllocation` can be the first use of a class, and that class's static initializer allocates.

The initializer counts even when something else always runs first, because the compiler does not prove the order. Move the use out of the marked method, or give the class an initializer that allocates nothing. A class whose initializer only stores constants is initialized before `main` and does not count.
