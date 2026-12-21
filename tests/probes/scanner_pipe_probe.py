"""Feeds lines to a program on a pipe with pauses and prints what appeared after each step."""
import os, select, subprocess, sys, time

def drain(p, secs):
    out = b""
    end = time.time() + secs
    while time.time() < end:
        r, _, _ = select.select([p.stdout], [], [], 0.05)
        if r:
            chunk = os.read(p.stdout.fileno(), 4096)
            if not chunk:
                break
            out += chunk
    return out.decode()

cmd = sys.argv[1:sys.argv.index("--")]
lines = sys.argv[sys.argv.index("--") + 1:]
p = subprocess.Popen(cmd, stdin=subprocess.PIPE, stdout=subprocess.PIPE)
print("start:", repr(drain(p, 1.5)))
for line in lines:
    p.stdin.write((line + "\n").encode()); p.stdin.flush()
    print(f"after {line!r}:", repr(drain(p, 1.0)))
p.stdin.close()
print("after close:", repr(drain(p, 1.5)))
p.wait()
