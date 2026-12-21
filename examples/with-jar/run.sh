#!/bin/sh
# Compiles this example to a native binary and runs it.
set -e
cd "$(dirname "$0")"
# A library, packaged as a jar.
javac -d library lib/money/Money.java
jar --create --file money.jar -C library .
# A program that uses it.
javac -cp money.jar -d classes Split.java
brolgac -cp classes:money.jar --main Split -o split
./split
