#!/bin/sh
# Probes for brolga issue #526: files, paths and host facts on macOS.
#
#     sh tests/probes/mac-files.sh [RESULTS_FILE]
#
# Needs JDK 25 on PATH. Apple's command line tools are needed for the C probes; without them the
# Java probes still run. Run it as an ordinary user. It takes under two minutes. The sources it
# builds, Mac*.java and Mac*.c, lie beside it.
#
# What this touches:
#   * It makes one new folder under $TMPDIR, does all its work there, and deletes it at the end.
#   * On a Mac it creates two small disk images in that folder (ExFAT and case-sensitive APFS),
#     mounts them inside the folder without showing them in Finder, and detaches them at the end.
#     On Linux it uses one new folder in /dev/shm in their place, and deletes that too.
#   * Inside the folder it sets file flags (including "locked"), ACL entries and extended
#     attributes on its own files.
#   * It reads the metadata of /, /dev, /dev/null, /tmp, /etc/localtime, /usr/share/zoneinfo and
#     /etc/mime.types, and reads your locale and time zone settings.
#   * It writes one results file: RESULTS_FILE, or macos-526-results.txt in the current folder.
#   * It uses no network and changes no setting.
#
# The results file holds no user name, home path, host name or serial number. Your locale and time
# zone are compared inside the script and reported as yes/no and as shapes such as "ll_UU".
set -u

refuse() {
    echo "$1" >&2
    exit 1
}

# Every path is made absolute here, because the probes run from the work folder.
src=$(CDPATH= cd -- "$(dirname -- "$0")" && pwd -P) || exit 1
out=${1:-macos-526-results.txt}
case $out in
    /*) ;;
    *) out=$PWD/$out ;;
esac

mac=no
[ "$(uname -s)" = Darwin ] && mac=yes

# These add options and a line of output to every Java run, and can name private paths.
unset JAVA_TOOL_OPTIONS JDK_JAVA_OPTIONS _JAVA_OPTIONS

[ "$(id -u)" != 0 ] || refuse "Run this as an ordinary user, not root."
command -v java >/dev/null || refuse "A JDK 25 must be on PATH."
version=$(javac -J-XX:-UsePerfData -version 2>/dev/null | sed -n 's/^javac \([0-9]*\).*/\1/p')
[ "${version:-0}" -ge 25 ] || refuse "A JDK 25 must be on PATH."

# The results file is checked before the probes run, without creating or emptying it.
case $out in */) refuse "$out is a folder. Name a results file." ;; esac
if [ -e "$out" ]; then
    [ -f "$out" ] && [ -w "$out" ] || refuse "Cannot write $out"
else
    trial=$(mktemp "$(dirname -- "$out")/.brolga526.XXXXXX" 2>/dev/null) || refuse "Cannot write $out"
    rm -f "$trial"
fi

work=
shm=
cleanup() {
    trap '' INT TERM HUP
    [ -n "$work" ] || return 0
    cd / || return
    if [ $mac = yes ]; then
        for name in exfat cs; do
            mount | grep -qF " on $work/mnt-$name (" || continue
            if ! hdiutil detach "$work/mnt-$name" -force -quiet; then
                echo "Could not detach $work/mnt-$name. Detach it, then delete $work." >&2
                return
            fi
        done
        chflags -R -P nouchg,nouappnd "$work" 2>/dev/null
        chmod -R -P -N "$work" 2>/dev/null
    fi
    for folder in "$work" ${shm:+"$shm"}; do
        chmod -R u+rwx "$folder" 2>/dev/null
        rm -rf "$folder"
    done
}
trap cleanup EXIT
trap 'exit 130' INT TERM HUP

work=$(mktemp -d "${TMPDIR:-/tmp}/brolga526.XXXXXX") || exit 1
work=$(cd "$work" && pwd -P) || exit 1

mkdir "$work/classes" "$work/raw" "$work/here"
cd "$work" || exit 1

echo "Building..." >&2
javac -J-XX:-UsePerfData -proc:none -d classes "$src/MacProbe.java" "$src/MacCopy.java" \
    "$src/MacNames.java" "$src/MacAttributes.java" "$src/MacHost.java" || exit 1
# A C probe that does not build leaves the compiler's messages in the results.
c_probes=
build() {
    name=$1
    shift
    if cc -o "mac-$name" "$@" 2>"raw/build-$name"; then
        c_probes="$c_probes $name"
    fi
}
if [ $mac = yes ] && xcode-select -p >/dev/null 2>&1; then
    build files "$src/MacFiles.c"
    build copyfile "$src/MacCopyfile.c"
    build settings "$src/MacSettings.c" -framework CoreFoundation
fi

# The other volumes are disk images inside the work folder.
volumes=
if [ $mac = yes ]; then
    for name in exfat cs; do
        fs=ExFAT
        [ $name = cs ] && fs="Case-sensitive APFS"
        if hdiutil create -quiet -size 40m -fs "$fs" -volname probe526 "$work/$name.dmg" \
            && mkdir "$work/mnt-$name" \
            && hdiutil attach -quiet -nobrowse -mountpoint "$work/mnt-$name" "$work/$name.dmg"; then
            volumes="$volumes $name"
        fi
    done
elif [ -d /dev/shm ] && shm=$(mktemp -d /dev/shm/brolga526.XXXXXX); then
    volumes=shm
fi

folder_of() {
    case $1 in
        same) echo "$work/here" ;;
        shm) echo "$shm" ;;
        *) echo "$work/mnt-$1" ;;
    esac
}

# A probe that hangs is killed, and its output says so.
probe() {
    limit=$1
    shift
    perl -e 'alarm shift; exec @ARGV' "$limit" "$@" 2>&1
    status=$?
    [ $status = 0 ] || echo "probe.status = $status"
}
jvm() {
    limit=$1
    shift
    probe "$limit" java -XX:-UsePerfData -Dprobe.seconds=60 -cp "$work/classes" "$@"
}

echo "Probing copies and moves..." >&2
others=
for name in $volumes; do others="$others $name=$(folder_of $name)"; done
jvm 90 MacCopy "$work/here" $others > raw/copy

echo "Probing names, attributes and descriptors..." >&2
for name in same $volumes; do
    folder=$(folder_of $name)
    { jvm 45 MacNames "$folder"; jvm 45 MacAttributes "$folder"; } > "raw/jvm-$name"
    : > "raw/c-$name"
    case $c_probes in *files*) probe 20 ./mac-files "$folder" >> "raw/c-$name" ;; esac
    case $c_probes in *copyfile*) probe 20 ./mac-copyfile "$folder" >> "raw/c-$name" ;; esac
done

echo "Probing properties, locale and zone..." >&2
mkdir names && : > "names/$(printf 'caf\303\251')"
argument=$(printf 'arg\303\251')
host() {
    jvm 20 MacHost "$work/names" "$argument"
}
clean_locale="env -u LC_ALL -u LC_CTYPE -u LC_MESSAGES -u LANG"
run_as() {
    label=$1
    shift
    "$@" java -XX:-UsePerfData -cp "$work/classes" MacHost "$work/names" "$argument" > "raw/env-$label" 2>&1
    case $c_probes in *settings*) "$@" ./mac-settings codeset > "raw/codeset-$label" 2>&1 ;; esac
}
host > raw/host
run_as LC_ALL=C env LC_ALL=C
run_as LANG=fr_CA.UTF-8 $clean_locale LANG=fr_CA.UTF-8
run_as LANG=fr_CA.ISO8859-1 $clean_locale LANG=fr_CA.ISO8859-1
run_as no-locale-variables $clean_locale
run_as TZ=Asia-Tokyo env TZ=Asia/Tokyo
run_as TZ=unknown env TZ=Nowhere/City
run_as TZ=empty env TZ=
: > raw/settings
case $c_probes in
    *settings*)
        probe 20 ./mac-settings > raw/settings
        $clean_locale LANG=fr_CA.UTF-8 ./mac-settings > raw/settings-fr 2>&1
        ;;
esac

# ---- report ------------------------------------------------------------------

year=$(date -u +%Y)
# Case numbers and the run's own timestamps differ between volumes without meaning anything.
normal() {
    sed -e 's/VOL_[a-z]*/ROOT/g' -e 's#ROOT/\([a-z]*\)[0-9][0-9]*#ROOT/\1#g' \
        -e 's/= f[0-9][0-9]*$/= f/' -e "s/$year-[0-9-]*T[0-9:.]*Z/NOW/g"
}
# Lines of the second file that the first does not have, and names only the first has.
differences() {
    awk -F' = ' 'NR == FNR { base[$1] = $0; next }
        { seen[$1] = 1; if (base[$1] != $0) print }
        END { for (k in base) if (!(k in seen)) print k " = absent here" }' "$1" "$2" | LC_ALL=C sort
}
copies_on() {
    grep -E "^(copy|replace)\.$1\." raw/copy | sed "s/^\([a-z]*\)\.$1\./\1./" | normal
}

# A locale or zone can be this Mac's own setting. Only values that the run asked for are shown.
hide_settings() {
    awk -F' = ' '
        /^locale\./ { if ($2 !~ /^(fr|CA|fr_CA|en|US|en_US|null)?$/) { print $1 " = differs from the first run"; next } }
        /^zone\.id / { if ($2 != "Asia/Tokyo" && $2 != "GMT") { print $1 " = differs from the first run"; next } }
        { print }'
}
value() {
    awk -F' = ' -v key="$1" '$1 == key { print $2 }' "$2"
}
# The language, script or region of a locale name.
part() {
    echo "$2" | awk -v want="$1" '{ sub(/@.*/, ""); n = split($0, t, /[-_]/)
        if (want == "language") { print t[1]; exit }
        for (i = 2; i <= n; i++) {
            if (want == "script" && length(t[i]) == 4) { print t[i]; exit }
            if (want == "region" && t[i] ~ /^([A-Z][A-Z]|[0-9][0-9][0-9])$/) { print t[i]; exit }
        } }'
}
equal() {
    [ "$1" = "$2" ] && echo yes || echo no
}
compare_locale() {
    preferred=$(value private.preferred raw/settings)
    current=$(value private.current raw/settings)
    for key in language script country; do
        of=$key
        [ $key = country ] && of=region
        java_value=$(value "locale.property user.$key" raw/host)
        [ "$java_value" = null ] && java_value=
        format=$(value "locale.property user.$key.format" raw/host)
        [ "$format" = null ] && format=
        echo "user.$key is empty = $(equal "$java_value" "")"
        echo "user.$key equals the preferred language's $of = $(equal "$java_value" "$(part $of "$preferred")")"
        echo "user.$key equals the current locale's $of = $(equal "$java_value" "$(part $of "$current")")"
        echo "user.$key.format is empty = $(equal "$format" "")"
        echo "user.$key.format equals the current locale's $of = $(equal "$format" "$(part $of "$current")")"
    done
    default=$(value locale.default raw/host)
    lang=${LC_ALL:-${LC_MESSAGES:-${LANG:-}}}
    echo "locale.default equals the locale variables = $(equal "$default" "${lang%%.*}")"
    for key in default display format; do
        echo "locale.$key shape = $(value locale.$key raw/host | sed 's/[a-z]/l/g;s/[A-Z]/U/g;s/[0-9]/9/g')"
    done
    if [ -s raw/settings-fr ]; then
        a=$(grep '^private\.' raw/settings)
        b=$(grep '^private\.' raw/settings-fr)
        echo "CoreFoundation's locale is the same under LANG=fr_CA = $(equal "$a" "$b")"
    fi
}

{
    echo "brolga #526 probe results"
    echo
    echo "== machine"
    echo "uname = $(uname -s) $(uname -r) $(uname -m)"
    [ $mac = yes ] && echo "sw_vers = $(sw_vers -productVersion)"
    java -version 2>&1 | head -n 1
    echo "ulimit -n = $(ulimit -n)"
    echo "volumes = same$volumes"
    echo "C probes built =$c_probes"
    for file in raw/build-*; do
        [ -s "$file" ] || continue
        echo
        echo "== C build messages, ${file#raw/build-}"
        head -n 20 "$file"
    done
    echo
    echo "== host, this environment"
    grep -v -e '^locale\.' -e '^zone\.id ' raw/host
    grep -v -e '^private\.' raw/settings
    echo
    echo "== default locale against the system's settings"
    if [ -s raw/settings ]; then compare_locale; else echo "not read on this system"; fi
    for file in raw/env-*; do
        label=${file#raw/env-}
        echo
        echo "== host under $label, lines that differ"
        differences raw/host "$file" | hide_settings
        [ -f "raw/codeset-$label" ] && cat "raw/codeset-$label"
    done
    echo
    echo "== copy and move, work volume"
    copies_on same | tee raw/copy-same
    grep -v -E '^(copy|replace)\.' raw/copy
    echo
    echo "== names and attributes, work volume"
    normal < raw/jvm-same | tee raw/jvm-same.normal
    echo
    echo "== C probes, work volume"
    normal < raw/c-same | tee raw/c-same.normal
    for name in $volumes; do
        echo
        echo "== $name volume, lines that differ from the work volume"
        copies_on $name > raw/copy-other
        differences raw/copy-same raw/copy-other
        normal < "raw/jvm-$name" > raw/jvm-other
        differences raw/jvm-same.normal raw/jvm-other
        normal < "raw/c-$name" > raw/c-other
        differences raw/c-same.normal raw/c-other
    done
} > raw/report 2>&1

# A last pass over the whole report for anything that names this Mac or its user.
SECRET_WORK=$work SECRET_SRC=$src SECRET_USER=$(id -un) SECRET_HOST=$(hostname) perl -pe '
    s/\Q$ENV{SECRET_WORK}\E/WORK/g;
    s/\Q$ENV{SECRET_SRC}\E/PROBES/g;
    s{/var/folders/[^/\s]+/[^/\s]+}{/var/folders/XX/YYYY}g;
    s/\Q$ENV{HOME}\E/HOME/g if length($ENV{HOME} // "") > 1;
    s/\b\Q$ENV{SECRET_USER}\E\b/USER/g if length($ENV{SECRET_USER}) > 2;
    s/\b\Q$ENV{SECRET_HOST}\E\b/HOSTNAME/gi if length($ENV{SECRET_HOST}) > 2;
' raw/report > report || exit 1
if ! cp report "$out"; then
    kept=$(mktemp "${TMPDIR:-/tmp}/brolga526-results.XXXXXX") && cp report "$kept" &&
        echo "Could not write $out. The results are in $kept." >&2
    exit 1
fi
echo "Wrote $out ($(wc -l < "$out" | tr -d ' ') lines). Please read it before posting it." >&2
