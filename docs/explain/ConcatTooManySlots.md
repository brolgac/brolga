# ConcatTooManySlots

A string-concatenation call site takes more argument slots than the JDK factory accepts. Recompile the concatenation from Java source so `javac` splits it.
