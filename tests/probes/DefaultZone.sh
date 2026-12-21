#!/bin/bash
# How OpenJDK 25 picks the default time zone on Linux, probed in bwrap with a private /etc and,
# where a row needs one, a private /usr/share/zoneinfo. Each row prints ZoneId.systemDefault()
# and TimeZone.getDefault().getID(). crates/brolgac/tests/differential/time.rs's
# java_time_default_zone_matches_openjdk replays most rows against our build; the rows here are the
# ones that test cannot replay or that settled a rule:
#
# - TZ: one leading ':' and then one leading 'posix/' are dropped. Valid IDs are region IDs,
#   ZoneId.SHORT_IDS keys (with a deprecation warning on stderr, once) and TimeZone custom IDs.
#   Anything else gives the C library's offset for now, truncated to minutes, as a custom ID; an
#   offset whose custom ID is out of range (24 hours) gives GMT. A custom ID past 18 hours throws
#   DateTimeException from ZoneId.of.
# - /etc/localtime as a link: the text, cleaned up, after its first "zoneinfo/", without one leading
#   'posix/', whether or not the target exists. Without "zoneinfo/", the link is read as a file.
# - /etc/localtime as a file: the first identical file under /usr/share/zoneinfo, depth first in
#   readdir order, following links, skipping hidden names, posixrules and localtime at any depth,
#   without one leading 'posix/'. No match, or no file, gives GMT.
#
# Run: bash tests/probes/DefaultZone.sh (needs bwrap and a JDK; set JAVA to the real java binary).
set -u
J=${JAVA:-$(dirname "$(readlink -f "$(command -v java)")")/java}
W=$(mktemp -d)
trap 'rm -rf "$W"' EXIT
Z=/usr/share/zoneinfo
cat > "$W/Def.java" <<'EOF'
public class Def {
    public static void main(String[] a) {
        System.out.println(java.time.ZoneId.systemDefault() + " | " + java.util.TimeZone.getDefault().getID());
    }
}
EOF
"$(dirname "$J")/javac" -d "$W" "$W/Def.java"
run() {
    local label=$1 tz=$2; shift 2
    printf '%-52s ' "$label"
    if [ "$tz" = UNSET ]; then
        bwrap --ro-bind / / --dev /dev --proc /proc --tmpfs /etc "$@" env -u TZ "$J" -cp "$W" Def 2>&1 | tr '\n' ' '
    else
        bwrap --ro-bind / / --dev /dev --proc /proc --tmpfs /etc "$@" env TZ="$tz" "$J" -cp "$W" Def 2>&1 | tr '\n' ' '
    fi
    echo
}
rome=(--symlink "$Z/Europe/Rome" /etc/localtime)

# The custom ID grammar at its edges: seconds, the 3-digit hmm form, and values the grammar refuses.
for tz in GMT+05:30:00 GMT+5:30:15 GMT+005 GMT+0005 GMT+5:300 GMT+18 GMT-23 GMT+05:30:60 '<-24>24' '<+19>-19'; do
    run "TZ=$tz" "$tz" "${rome[@]}"
done

# Link text clean-up: '.', '..' and '//' before the search, a trailing slash kept.
for t in "$Z/Asia/Tokyo//" "$Z/Asia/Tokyo/.." "$Z/Asia/Tokyo/../Tokyo" "/../usr/share/zoneinfo/Asia/Tokyo" \
        "../../usr/share/zoneinfo/Asia/Tokyo" "zoneinfo/Asia/Tokyo" "/etc/zoneinfo/../y/Asia/Tokyo" "/etc/zoneinfoX/Asia/Tokyo"; do
    run "link $t" UNSET --symlink "$t" /etc/localtime
done

# A link to an ID that names no zone, whose target exists: the C library's offset, not GMT.
own=$W/own1; mkdir -p "$own/right/Asia"; cp "$Z/Asia/Tokyo" "$own/right/Asia/Tokyo"
run "link to existing right/Asia/Tokyo" UNSET --ro-bind "$own" "$Z" --symlink "$Z/right/Asia/Tokyo" /etc/localtime
run "TZ=right/Asia/Tokyo, file exists" right/Asia/Tokyo --ro-bind "$own" "$Z" "${rome[@]}"

# The walk: which of two identical files wins. On tmpfs, newer entries list first.
cp "$Z/Asia/Tokyo" "$W/tokyo"
for order in "Asia/Tokyo Japan" "Japan Asia/Tokyo" "Asia/Tokyo Asia/Aaa" "Zzz/Tokyo Asia/Tokyo" "Asia/Tokyo right/Asia/Tokyo" \
        "Asia/Tokyo zone.tab" "Asia/Tokyo Factory"; do
    dir=$(mktemp -d "$W/zi.XXXX")
    for name in $order; do mkdir -p "$dir/$(dirname "$name")"; cp "$Z/Asia/Tokyo" "$dir/$name"; done
    run "copy; zoneinfo made in order: $order" UNSET --ro-bind "$dir" "$Z" --ro-bind "$W/tokyo" /etc/localtime
done
