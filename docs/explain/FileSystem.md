# FileSystem

This library has common file operations but lacks `Path.toUri` and file/path methods that take or return a `URI`.

A path’s text is not a URI: escaping and authority rules differ. There is no short replacement for `toUri` here. Run code that requires a URI on a JVM.
