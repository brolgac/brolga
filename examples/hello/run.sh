#!/bin/sh
# Compiles this example to a native binary and runs it.
set -e
cd "$(dirname "$0")"
javac -d classes Hello.java
brolgac -cp classes --main Hello -o hello
./hello
