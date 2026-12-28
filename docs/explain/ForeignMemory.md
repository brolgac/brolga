# ForeignMemory

This library has the native memory part of `java.lang.foreign` and calls to C that take and return numbers and pointers: the global, confined and shared arenas, native `MemorySegment`s with `ofAddress`, `fill`, `copy`, `mismatch` and `toArray`, value and group layouts, `SegmentAllocator`, `Linker.downcallHandle` and `SymbolLookup`. A handle is called with `invokeExact`. It supports structs and unions by value, variable arguments and captured `errno`. Callbacks with scalar arguments and results work through `upcallStub`. It lacks struct callbacks, `Arena.ofAuto`, segments over arrays or buffers, streams and `VarHandle` access. Most of the calling side is planned in #379.

For `ofAuto`, use a shared arena and close it. For a segment over an array, allocate a native one and copy to and from the array with `MemorySegment.copy`. Run struct callbacks on a JVM.
