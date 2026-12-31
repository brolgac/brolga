#!/usr/bin/env bash
# Independent native/JVM producers, then cross-read every stream on both implementations.
set -eu
here=$(cd "$(dirname "$0")" && pwd)
repo=$(cd "$here/../.." && pwd)
work=$1
shift
compiler=${BROLGAC:-${CARGO_TARGET_DIR:-$repo/target}/release/brolgac}
mkdir -p "$work/classes"
javac -proc:none -nowarn -d "$work/classes" "$here/CompareDeflate.java" "$repo/tests/inflate-compare/Inputs.java"
"$compiler" -cp "$work/classes" --main=CompareDeflate -o "$work/compare"
compare() {
    java ${DEFLATE_JAVA_OPTS:-} -cp "$work/classes" CompareDeflate "$1" "$work/jvm.streams" "${@:2}" > "$work/jvm.txt"
    "$work/compare" "$1" "$work/native.streams" "${@:2}" > "$work/native.txt"
    diff -u "$work/jvm.txt" "$work/native.txt"
    java ${DEFLATE_JAVA_OPTS:-} -cp "$work/classes" CompareDeflate read "$work/native.streams" > "$work/jvm-read.txt"
    "$work/compare" read "$work/jvm.streams" > "$work/native-read.txt"
    "$work/compare" read "$work/native.streams" > "$work/self-read.txt"
    diff -u "$work/native.txt" "$work/jvm-read.txt"
    diff -u "$work/jvm.txt" "$work/native-read.txt"
    diff -u "$work/native.txt" "$work/self-read.txt"
    cp "$work/native.txt" "$work/result-${1}-${2:-all}-${3:-all}.txt"
    cat "$work/native.txt"
    rm "$work/jvm.streams" "$work/native.streams"
}
if [ "$1" = random ]; then
    minutes=$2
    seed=${3:-934}
    budget=$(python3 -c 'import sys; print(max(1,int(float(sys.argv[1])*60)))' "$minutes")
    until_second=$((SECONDS + budget))
    while [ "$SECONDS" -lt "$until_second" ]; do
        compare random 100 "$seed"
        seed=$((seed + 100))
    done
else
    compare "$@"
fi
