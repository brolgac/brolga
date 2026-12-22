#!/bin/sh
# Probes for brolga issue #526: files, paths and host facts on macOS.
#
#     sh tests/probes/mac-files.sh
#
# On macOS it runs only in a job on a machine that GitHub hosts and then deletes
# (.github/workflows/mac-probes.yml). It leaves its files behind, sets file flags and ACL entries
# on them, and attaches a disk image that it never detaches. On Linux it runs for this
# repository's own tests, with a new folder in /dev/shm as the second volume.
#
# Everything goes to standard output. A fact is "key = value", written when it is known. A line
# that starts with "#" is detail. It needs JDK 25 on PATH.
set -u
unset CDPATH JAVA_TOOL_OPTIONS JDK_JAVA_OPTIONS _JAVA_OPTIONS

refuse() {
    printf '%s\n' "$1" >&2
    exit 1
}

mac=no
if [ "$(uname -s)" = Darwin ]; then
    mac=yes
    [ "${GITHUB_ACTIONS:-}" = true ] && [ "${RUNNER_ENVIRONMENT:-}" = github-hosted ] ||
        refuse "Not run: this is not a GitHub Actions job on a machine that GitHub hosts. The script
leaves locked files and a mounted disk image behind, so it is only for a machine that is deleted."
fi
[ "$(id -u)" != 0 ] || refuse "Run this as an ordinary user, not root."

java=$(command -v java) || refuse "A JDK 25 must be on PATH."
javac=$(command -v javac) || refuse "A JDK 25 must be on PATH."
# The system's own tools come first, for their options.
[ $mac = no ] || PATH=/usr/bin:/bin:/usr/sbin:/sbin:$PATH

src=$(cd "$(dirname "$0")" && pwd -P) || exit 1
work=$(mktemp -d "${TMPDIR:-/tmp}/brolga526.XXXXXX") || exit 1
work=$(cd "$work" && pwd -P) || exit 1
cd "$work" || exit 1
mkdir classes here names tmpdir-moved || exit 1

# limited SECONDS reap|keep keep|clear COMMAND...
# Runs a command in a process group of its own, which is killed at the limit. With "reap" the
# group is also killed when the command ends. With "clear" the command gets no locale variables.
# The status is 124 after the limit.
limiter='
my ($seconds, $mode, $locale) = splice @ARGV, 0, 3;
delete @ENV{grep { /^(LC_|LANG$|LANGUAGE$)/ } keys %ENV} if $locale eq "clear";
my $child = fork;
die "fork: $!\n" unless defined $child;
if (!$child) {
    setpgrp 0, 0;
    exec { $ARGV[0] } @ARGV;
    die "cannot run $ARGV[0]: $!\n";
}
setpgrp $child, $child;
my $late;
$SIG{ALRM} = sub { $late = 1; kill "KILL", -$child };
$SIG{INT} = $SIG{TERM} = $SIG{HUP} = sub { kill "KILL", -$child; exit 130 };
alarm $seconds;
waitpid $child, 0;
my $status = $?;
alarm 0;
kill "KILL", -$child if $mode eq "reap";
exit 124 if $late;
exit($status & 127 ? 128 + ($status & 127) : $status >> 8);
'
limited() {
    perl -e "$limiter" "$@"
}

# ---- sections ------------------------------------------------------------------

begin() {
    current=$1 state=complete
    printf '\n== begin %s\n' "$1"
}
# step SECONDS keep|clear COMMAND...
step() {
    seconds=$1 locale=$2
    shift 2
    limited "$seconds" reap "$locale" "$@" < /dev/null 2>&1
    status=$?
    case $status in
        0) ;;
        124) state=timed-out ;;
        *)
            state=failed
            printf '\n# exit status %s\n' "$status"
            ;;
    esac
}
finish() {
    printf '\n== end %s %s\n' "$current" "$state"
}
skip() {
    printf '\n== skip %s %s\n' "$1" "$2"
}
fact() {
    printf '%s = %s\n' "$1" "$2"
}

# ---- the machine, the builds and the second volume -----------------------------

begin machine
fact uname "$(uname -s -r -m)"
[ $mac = no ] || fact macos "$(sw_vers -productVersion) ($(sw_vers -buildVersion))"
fact java "$("$javac" -version 2>&1)"
fact ulimit.open-files "$(ulimit -Sn)"
fact ulimit.open-files.hard "$(ulimit -Hn)"
fact work "$work"

limited 180 reap keep "$javac" -proc:none -encoding UTF-8 -d classes \
    "$src/MacProbe.java" "$src/MacCopy.java" "$src/MacNames.java" "$src/MacAttributes.java" \
    "$src/MacHost.java" 2>&1 || refuse "The Java probes did not build."

built_files=no built_copyfile=no built_settings=no
build() {
    name=$1
    shift
    if limited 120 reap keep cc -o "mac-$name" "$@" 2>&1; then
        eval "built_$name=yes"
    fi
    eval "fact built.$name \$built_$name"
}
second='' volume=''
if [ $mac = yes ]; then
    build files "$src/MacFiles.c"
    build copyfile "$src/MacCopyfile.c"
    build settings "$src/MacSettings.c" -framework CoreFoundation
    # The attach may leave a helper running, which "keep" spares.
    if limited 90 reap keep hdiutil create -quiet -size 40m -fs ExFAT -volname probe526 "$work/exfat.dmg" 2>&1 &&
        mkdir exfat &&
        limited 90 keep keep hdiutil attach -quiet -nobrowse -noautoopen -mountpoint "$work/exfat" \
            "$work/exfat.dmg" 2>&1 &&
        [ "$(stat -f %d "$work/exfat")" != "$(stat -f %d "$work")" ]; then
        second=$work/exfat volume=exfat
    fi
else
    second=$(mktemp -d /dev/shm/brolga526.XXXXXX) && volume=shm
fi
fact volume.second "${second:-none}"
finish

# ---- host, locale and zone -----------------------------------------------------

# A file and an argument whose names are not ASCII.
: > "names/$(printf 'caf\303\251')"
argument=$(printf 'arg\303\251')

begin host
step 60 keep "$java" -cp classes MacHost host
finish

# host_run LABEL MODE ENV_ARGUMENT
# Runs the host probe under one setting, with no other locale variables.
host_run() {
    begin "env.$1"
    step 60 clear env "$3" "$java" -cp classes MacHost "$2" "$work/names" "$argument"
    if [ $built_settings = yes ]; then
        case $2 in
            locale) step 30 clear env "$3" ./mac-settings codeset ;;
            tmpdir) step 30 clear env "$3" ./mac-settings tmpdir ;;
        esac
    fi
    finish
}
# Two languages, so that at least one differs from the system's own setting.
host_run lc-all-c locale LC_ALL=C
host_run lang-is locale LANG=is_IS.UTF-8
host_run lang-ja locale LANG=ja_JP.UTF-8
host_run lang-is-latin1 locale LANG=is_IS.ISO8859-1
host_run no-locale locale PROBE526=1
host_run tz-tokyo zone TZ=Asia/Tokyo
host_run tz-unknown zone TZ=Nowhere/City
host_run tz-empty zone TZ=
host_run tz-unset zone -uTZ
host_run tmpdir-moved tmpdir "TMPDIR=$work/tmpdir-moved"

# settings LABEL ENV_ARGUMENT
settings() {
    begin "settings$1"
    step 30 clear env "$2" ./mac-settings settings
    finish
}
if [ $built_settings = yes ]; then
    settings '' -uTZ
    settings .lang-is LANG=is_IS.UTF-8
    settings .lang-ja LANG=ja_JP.UTF-8
elif [ $mac = yes ]; then
    skip settings build-failed
fi

# ---- volumes -------------------------------------------------------------------

# java_probe SECTION SECONDS CLASS ARGUMENT...
# A Java probe under one locale, which starts no new case in the last quarter of SECONDS.
java_probe() {
    begin "$1"
    seconds=$2
    shift 2
    step "$seconds" clear env LANG=en_US.UTF-8 "$java" "-Dprobe.seconds=$((seconds * 3 / 4))" \
        "-Dprobe.statfs=$statfs" -cp classes "$@"
    finish
}

# probe_volume NAME FOLDER
probe_volume() {
    java_probe "copy.$1" 200 MacCopy "$work/here" "$2"
    java_probe "names.$1" 120 MacNames "$2"
    java_probe "attrs.$1" 120 MacAttributes "$2"
    [ $mac = yes ] || return 0
    for probes in files copyfile; do
        eval "built=\$built_$probes"
        if [ "$built" = yes ]; then
            begin "$probes.$1"
            step 60 clear "./mac-$probes" "$2"
            finish
        else
            skip "$probes.$1" build-failed
        fi
    done
}

statfs=''
[ $built_files = no ] || statfs=$work/mac-files
probe_volume same "$work/here"
if [ -n "$second" ]; then
    probe_volume "$volume" "$second"
else
    skip second-volume not-made
fi
