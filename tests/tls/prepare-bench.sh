#!/bin/bash
# Build release measurement clients. The compiler and its runtime must already be release builds.
set -eu
compiler=$(realpath "$1")
out=$(realpath -m "$2")
root=$(cd "$(dirname "$0")/../.." && pwd)
mkdir -p "$out/classes"
javac -proc:none -d "$out/classes" "$root/tests/tls/TlsBenchmark.java" "$root/tests/tls/TlsOracleFactory.java"
"$compiler" --no-project -cp "$out/classes" --main=TlsBenchmark -o "$out/tls-benchmark"
for entry in TlsAbsent SocketLoopback ForeignCalls; do
    javac -proc:none -d "$out/classes" "$root/tests/fixtures/$entry.java"
    "$compiler" --no-project -cp "$out/classes" --main="$entry" -o "$out/$entry"
done
for entry in TlsSize PlainSize; do
    javac -proc:none -d "$out/classes" "$root/tests/tls/$entry.java"
    "$compiler" --no-project -cp "$out/classes" --main="$entry" -o "$out/$entry"
done
python3 - "$out" <<'PY'
import pathlib,subprocess,sys
folder=pathlib.Path(sys.argv[1])
for entry in ['TlsAbsent','SocketLoopback','ForeignCalls','PlainSize','TlsSize','tls-benchmark']:
    path=folder/entry
    for row in subprocess.check_output(['size','-A',str(path)],text=True).splitlines():
        if row.startswith('.text '): print(entry,'release stripped file',path.stat().st_size,'text',row.split()[1])
PY
