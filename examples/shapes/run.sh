#!/bin/sh
# Compiles this example to a native binary and runs it.
set -e
cd "$(dirname "$0")"
javac -d classes Shapes.java
brolgac -cp classes --main Shapes -o shapes
./shapes
