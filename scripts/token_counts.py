#!/usr/bin/env python3
"""Sum token use per model from Claude Code transcripts, one count per request."""
import glob, json, sys, collections

roots = sys.argv[1:]
if not roots:
    sys.exit("usage: token_counts.py TRANSCRIPT_FOLDER...")
seen = set()
tot = collections.defaultdict(lambda: [0, 0, 0, 0, 0])
per_file = collections.defaultdict(lambda: [0, 0, 0])
first = last = None
for root in roots:
    for path in glob.glob(root + "/**/*.jsonl", recursive=True):
        for line in open(path, errors="replace"):
            if '"usage"' not in line:
                continue
            try:
                d = json.loads(line)
            except ValueError:
                continue
            m = d.get("message") or {}
            u = m.get("usage")
            if d.get("type") != "assistant" or not u:
                continue
            key = d.get("requestId") or m.get("id")
            if key in seen:
                continue
            seen.add(key)
            model = m.get("model", "?")
            if model == "<synthetic>":
                continue
            t = d.get("timestamp")
            if t:
                first = min(first or t, t)
                last = max(last or t, t)
            row = tot[model]
            row[0] += 1
            row[1] += u.get("input_tokens", 0)
            row[2] += u.get("cache_creation_input_tokens", 0)
            row[3] += u.get("cache_read_input_tokens", 0)
            row[4] += u.get("output_tokens", 0)
            f = per_file[path]
            f[0] += 1
            f[1] += u.get("cache_read_input_tokens", 0)
            f[2] += u.get("output_tokens", 0)
print("span", first, last)
s = [0] * 5
for model, r in sorted(tot.items(), key=lambda kv: -kv[1][3]):
    print(f"{model:28} {r[0]:7} {r[1]/1e6:9.2f} {r[2]/1e6:9.2f} {r[3]/1e6:10.2f} {r[4]/1e6:8.2f}")
    s = [a + b for a, b in zip(s, r)]
print(f"{'total':28} {s[0]:7} {s[1]/1e6:9.2f} {s[2]/1e6:9.2f} {s[3]/1e6:10.2f} {s[4]/1e6:8.2f}")
all_tok = sum(s[1:])
print(f"cache-read share {s[3]/all_tok:.3%}  output share {s[4]/all_tok:.3%}")
p, r = max(per_file.items(), key=lambda kv: kv[1][1])
print("largest", p.split('/')[-1], r[0], f"{r[1]/1e6:.0f} {r[2]/1e6:.1f}")
