#!/usr/bin/env bash
# Keep compression, generation and all decisions about which call comes next on the JVM.
set -euo pipefail
here=$(cd "$(dirname "$0")" && pwd)
repo=$(cd "$here/../.." && pwd)
work=$1
shift
compiler=${BROLGAC:-${CARGO_TARGET_DIR:-$repo/target}/release/brolgac}
mkdir -p "$work/classes"
javac -proc:none -nowarn -d "$work/classes" "$here"/*.java "$repo/tests/fixtures/packages/inflate/deflate/Bits.java"
"$compiler" -cp "$work/classes" --main=Replay -o "$work/replay"
java ${INFLATE_JAVA_OPTS:-} -cp "$work/classes" Compare "$@" | "$work/replay"
