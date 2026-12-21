# ProcessExecution

This library cannot start another program through `ProcessBuilder` or `Runtime.exec`, or query the current process ID through `ProcessHandle`.

There is no in-program substitute for creating a child process. Run that part on a JVM or have the caller start the other program.
