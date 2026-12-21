---
name: Bug
about: A built program behaves differently from the JVM, or brolgac crashes or rejects a valid program
labels: bug
---

<!-- If brolgac says a JDK class or method is missing, use "JVM parity" instead. The status page, status.html on the Releases page, lists every known difference and every feature that is only partly supported. -->

## Steps to reproduce

<!-- Paste the smallest complete program that shows the bug, with its imports and main method. Name each library it needs, with the version. -->

```java

```

<!-- Paste every command you ran, from javac to running the program. Paste your brolga.toml too if you have one. -->

```console

```

## Expected

<!-- What OpenJDK 25 does: run the same class files with java, and paste all of the output and the exit status. -->

```text

```

## Actual

<!-- What brolgac does: paste all of the built program's output and its exit status. If the build failed, paste what brolgac printed. If brolgac crashed, build again with --verify-codegen and paste that output. -->

```text

```

## Versions and platform

<!-- Paste what these commands print, and add your Linux distribution. -->

```console
$ java -version

$ brolgac --version

$ uname -m

```
