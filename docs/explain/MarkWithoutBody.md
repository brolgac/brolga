# MarkWithoutBody

`@NoAllocation` stands on an abstract, interface or native method. It has no body to check, and the mark is not inherited by the methods that override it.

Put the mark on each implementation that must not allocate, or on the method that calls through the interface: a check of that method counts every implementation it can run.
