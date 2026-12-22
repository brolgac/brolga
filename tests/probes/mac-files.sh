#!/bin/sh
# Probes for brolga issue #526: files, paths and host facts on macOS.
#
#     sh /path/to/mac-files.sh
#
# Run it as an ordinary user, from a folder you can write to. Pick one outside Desktop, Documents,
# Downloads, iCloud Drive and external drives, so that macOS has no reason to ask for permission.
# It needs JDK 25 on PATH. Apple's command line tools are needed for the C probes; without them the
# Java probes still run. Every step has a time limit, so a stuck one is cut off. Its sources,
# Mac*.java and Mac*.c, lie beside it.
#
# What you post
#   The script makes one new folder, brolga526-results.XXXXXX, in the current folder.
#     post-this.txt    attach this to the issue. It holds fixed keys with checked values.
#     private-log.txt  keep this one. It can name your computer, folders and settings.
#
# What else it touches
#   * It does its work in one new folder under $TMPDIR, which it deletes at the end. TMPDIR, and
#     the folder of the sources, must be plain paths: letters, digits and / . _ + - only.
#   * On a Mac it creates two 40 MB disk images in that folder (ExFAT and case-sensitive APFS),
#     mounts them inside it without showing them in Finder, and detaches them at the end. When it
#     can't tell that they are detached, it deletes nothing and says what to do. On Linux it uses
#     one new folder in /dev/shm in their place.
#   * Inside those folders it sets file flags (including "locked"), ACL entries and extended
#     attributes on its own files.
#   * It reads the metadata of /, /dev, /dev/null, /tmp, /etc/localtime, /usr/share/zoneinfo and
#     /etc/mime.types, and reads your locale and time zone settings.
#   * It uses no network and changes no setting.
set -u
unset CDPATH
unset JAVA_TOOL_OPTIONS JDK_JAVA_OPTIONS _JAVA_OPTIONS
umask 022

# Where the system's own tools are. A Mac's PATH can put other ones with other options first.
system_path=/usr/bin:/bin:/usr/sbin:/sbin

refuse() {
    printf '%s\n' "$1" >&2
    exit 1
}

# limited SECONDS reap|keep keep|clear COMMAND...
# Runs a command in a process group of its own, which is killed at the limit or on an interrupt.
# With "reap" the group is also killed when the command ends. With "clear" the command gets no
# locale variables. The status is 124 after the limit.
limiter='
use POSIX qw(WNOHANG);
my ($seconds, $mode, $locale) = splice @ARGV, 0, 3;
delete @ENV{grep { /^(LC_|LANG$|LANGUAGE$)/ } keys %ENV} if $locale eq "clear";
my $signal;
for my $name (qw(INT TERM HUP)) {
    $SIG{$name} = sub { $signal = $name } unless ($SIG{$name} || "") eq "IGNORE";
}
my $child = fork;
die "fork: $!\n" unless defined $child;
if (!$child) {
    setpgrp 0, 0;
    exec { $ARGV[0] } @ARGV;
    warn "cannot run $ARGV[0]: $!\n";
    POSIX::_exit(127);
}
setpgrp $child, $child;
my $status;
sub wait_for {
    my ($end) = @_;
    while (!defined $status && time < $end) {
        if (waitpid($child, WNOHANG) == $child) { $status = $?; }
        else { select undef, undef, undef, 0.05; }
    }
}
my $end = time + $seconds;
while (!defined $status && !$signal && time < $end) {
    wait_for(time + 1);
}
if (!defined $status) {
    kill "TERM", -$child;
    kill "CONT", -$child;
    wait_for(time + 3);
    kill "KILL", -$child;
    wait_for(time + 3);
    if ($signal) { $SIG{$signal} = "DEFAULT"; kill $signal, $$; }
    exit 124;
}
kill "KILL", -$child if $mode eq "reap";
if ($signal) { $SIG{$signal} = "DEFAULT"; kill $signal, $$; }
exit($status & 127 ? 128 + ($status & 127) : $status >> 8);
'
limited() {
    perl -e "$limiter" "$@"
}

# Succeeds for a path of letters, digits and / . _ + - only.
plain() (
    LC_ALL=C
    case $1 in
        *[!A-Za-z0-9/._+-]*) exit 1 ;;
    esac
)

# ---- what is needed, before anything is created --------------------------------

# Both folders are made absolute, and a trailing "x" keeps a newline at the end of a name.
case $0 in
    */*) src=${0%/*} ;;
    *) src=. ;;
esac
case $src in
    /*) ;;
    *) src=./$src ;;
esac
src=$(cd -- "$src/" && pwd -P && echo x) || exit 1
src=${src%?x}
plain "$src" || refuse "The probe sources are in a folder whose path holds more than letters, digits and / . _ + - . Move them to a plain folder."

tmp=${TMPDIR:-/tmp}
case $tmp in
    /*) parent=$tmp ;;
    *) parent=./$tmp ;;
esac
parent=$(cd -- "$parent" 2>/dev/null && pwd -P && echo x) || refuse "TMPDIR is not a folder. Set TMPDIR to a plain folder, such as /tmp."
parent=${parent%?x}
plain "$tmp" && plain "$parent" || refuse "TMPDIR holds more than letters, digits and / . _ + - . Set TMPDIR to a plain folder, such as /tmp."

command -v perl >/dev/null || refuse "perl must be on PATH."
mac=no platform=linux
if [ "$(limited 10 reap keep uname -s)" = Darwin ]; then
    mac=yes platform=mac
fi

java=$(command -v java) || refuse "A JDK 25 must be on PATH."
javac=$(command -v javac) || refuse "A JDK 25 must be on PATH."
case $java in /*) ;; *) java=$PWD/$java ;; esac
case $javac in /*) ;; *) javac=$PWD/$javac ;; esac
[ $mac = no ] || PATH=$system_path:$PATH

[ "$(limited 10 reap keep id -u)" != 0 ] || refuse "Run this as an ordinary user, not root."
javac_version=$(limited 60 reap keep "$javac" -J-XX:-UsePerfData -version 2>/dev/null)
javac_version=${javac_version#javac }
javac_version=${javac_version%%[!0-9.]*}
[ "${javac_version%%.*}" -ge 25 ] 2>/dev/null || refuse "A JDK 25 must be on PATH."

# ---- results, work folder and cleanup ------------------------------------------

results='' work='' shm='' current='' state=''
made_exfat=no made_cs=no attach_exfat=none attach_cs=none images=no

# Rewrites post-this.txt from the private log.
report() {
    [ -n "$work" ] && [ -f "$work/classes/MacReport.class" ] || return 0
    limited 60 reap keep "$java" -XX:-UsePerfData -cp "$work/classes" MacReport "$platform" \
        < "$log" > "$results/post-this.new" 2>> "$log" &&
        limited 10 reap keep mv -f -- "$results/post-this.new" "$results/post-this.txt"
}

# The number of the device that holds a path, in $number.
device() {
    number=
    limited 10 reap keep stat -f %d "$1" > "$work/device" 2>> "$log" || return 1
    read -r number < "$work/device" || return 1
    case $number in
        '' | *[!0-9-]*) return 1 ;;
    esac
}

# Whether an image's folder holds another device than the work folder: 0 yes, 1 no, 2 can't tell.
mounted() {
    device "$work" || return 2
    work_device=$number
    device "$work/mnt-$1" || return 2
    [ "$number" != "$work_device" ]
}

# Detaches one image. Succeeds only when it is sure that nothing is mounted on its folder, and that
# no unfinished attach can mount something there later.
release() {
    eval "made=\$made_$1 attach=\$attach_$1"
    [ "$made" = yes ] || return 0
    for force in no yes; do
        mounted "$1"
        case $? in
            1) break ;;
            2) return 1 ;;
        esac
        if [ $force = no ]; then
            limited 60 reap keep hdiutil detach "$work/mnt-$1" -quiet >> "$log" 2>&1
        else
            limited 60 reap keep hdiutil detach "$work/mnt-$1" -force -quiet >> "$log" 2>&1
        fi
    done
    mounted "$1"
    [ $? = 1 ] && [ "$attach" != unknown ]
}

# Succeeds when the system lists no attached image from the work folder.
nothing_attached() {
    [ $images = yes ] || return 0
    limited 30 reap keep hdiutil info > "$work/attached" 2>> "$log" || return 1
    # The folder's own random name matches /var and /private/var alike.
    limited 10 reap keep grep -qF -- "${work##*/}/" "$work/attached"
    [ $? = 1 ]
}

# Deletes a folder this script made, without crossing into another file system. chflags and chmod -N
# get no symbolic link, because chmod -N would act on the file the link names.
remove() {
    limited 60 reap keep chmod -R u+rwx "$1" > /dev/null 2>&1
    if [ $mac = yes ]; then
        limited 60 reap keep find "$1" -xdev ! -type l -exec chflags nouchg,nouappnd {} + >> "$log" 2>&1
        limited 60 reap keep find "$1" -xdev ! -type l -exec chmod -N {} + >> "$log" 2>&1
        limited 60 reap keep chmod -R u+rwx "$1" >> "$log" 2>&1
        limited 60 reap keep rm -rf -x "$1" >> "$log" 2>&1
    else
        limited 60 reap keep rm -rf --one-file-system "$1" >> "$log" 2>&1
    fi
    [ ! -e "$1" ] || printf 'Some of %s could not be deleted. See %s.\n' "$1" "$log" >&2
}

delete_work() {
    cd / || return
    if [ $mac = yes ]; then
        gone=yes
        release exfat || gone=no
        release cs || gone=no
        nothing_attached || gone=no
        if [ $gone = no ]; then
            printf '\nNothing was deleted, because a disk image may still be attached or mounted.\n' >&2
            printf 'Run "hdiutil info", and "hdiutil detach <device>" for each image that lies under\n' >&2
            printf '%s\n' "$work" >&2
            printf 'When it lists none of them, these delete the folder and its locked files:\n' >&2
            printf '  chmod -R u+rwx %s\n' "$work" >&2
            printf '  find %s -xdev ! -type l -exec chflags nouchg,nouappnd {} +\n' "$work" >&2
            printf '  find %s -xdev ! -type l -exec chmod -N {} +\n' "$work" >&2
            printf '  chmod -R u+rwx %s\n' "$work" >&2
            printf '  rm -rf -x %s\n' "$work" >&2
            return
        fi
    fi
    remove "$work"
    [ -z "$shm" ] || remove "$shm"
}

cleanup() {
    trap '' INT TERM HUP
    [ -n "$results" ] || return 0
    [ -z "$current" ] || printf '\n== end %s interrupted\n' "$current" >> "$log"
    report
    [ -z "$work" ] || delete_work
    printf '\nThe results are in %s\n' "$results" >&2
    printf '  post-this.txt    attach this to the issue\n' >&2
    printf '  private-log.txt  keep this one to yourself\n' >&2
}
trap cleanup EXIT
trap 'exit 130' INT TERM HUP

here=$(pwd -P && echo x) || exit 1
here=${here%?x}
results=$(limited 10 reap keep mktemp -d "$here/brolga526-results.XXXXXX") ||
    refuse "Cannot make a folder here. Run this from a folder you can write to."
log=$results/private-log.txt
limited 10 reap keep chmod 700 "$results" || exit 1
printf 'PRIVATE. Do not post this file. It can name your computer, your folders and your settings.\n' > "$log"
printf 'brolga #526 probe results\nsections.missing = all\n' > "$results/post-this.txt"

work=$(limited 10 reap keep mktemp -d "$parent/brolga526.XXXXXX") || exit 1
cd -- "$work" || exit 1
limited 10 reap keep mkdir classes here home names tmp tmpdir-moved || exit 1

# ---- sections ------------------------------------------------------------------

begin() {
    current=$1 state=complete
    printf 'Probing %s\n' "$1" >&2
    printf '\n== begin %s\n' "$1" >> "$log"
}
# step SECONDS keep|clear COMMAND...
step() {
    seconds=$1 locale=$2
    shift 2
    limited "$seconds" reap "$locale" "$@" >> "$log" 2>&1 < /dev/null
    status=$?
    case $status in
        0) ;;
        124) state=timed-out ;;
        *)
            state=failed
            printf '\n# exit status %s\n' "$status" >> "$log"
            ;;
    esac
}
finish() {
    printf '\n== end %s %s\n' "$current" "$state" >> "$log"
    current=''
    report
}
skip() {
    printf '\n== skip %s %s\n' "$1" "$2" >> "$log"
}
fact() {
    printf '%s = %s\n' "$1" "$2" >> "$log"
}

printf 'Building...\n' >&2
limited 180 reap keep "$javac" -J-XX:-UsePerfData -proc:none -encoding UTF-8 -d classes \
    "$src/MacProbe.java" "$src/MacReport.java" "$src/MacCopy.java" "$src/MacNames.java" \
    "$src/MacAttributes.java" "$src/MacHost.java" >> "$log" 2>&1 ||
    refuse "The Java probes did not build. The private log says why."

# ---- the machine, the C probes and the other volumes ---------------------------

begin machine
fact uname.s "$(limited 10 reap keep uname -s)"
fact uname.m "$(limited 10 reap keep uname -m)"
kernel=$(limited 10 reap keep uname -r)
fact kernel "${kernel%%[!0-9.]*}"
[ $mac = no ] || fact macos "$(limited 30 reap keep sw_vers -productVersion)"
fact java "$javac_version"
fact ulimit.open-files "$(ulimit -n)"

compiler=no
built_files=no built_copyfile=no built_settings=no
build() {
    name=$1
    shift
    if limited 120 reap keep env TMPDIR="$work/tmp" cc -o "mac-$name" "$@" >> "$log" 2>&1; then
        eval "built_$name=yes"
    fi
    eval "fact built.$name \$built_$name"
}
if [ $mac = yes ]; then
    if limited 30 reap keep xcode-select -p > /dev/null 2>&1; then
        compiler=yes
    fi
    fact c-compiler $compiler
    if [ $compiler = yes ]; then
        build files "$src/MacFiles.c"
        build copyfile "$src/MacCopyfile.c"
        build settings "$src/MacSettings.c" -framework CoreFoundation
    fi
fi

# image NAME FILESYSTEM. Succeeds when the image is mounted inside the work folder.
image() {
    images=yes
    limited 90 reap keep hdiutil create -quiet -size 40m -fs "$2" -volname probe526 "$work/$1.dmg" >> "$log" 2>&1 || return 1
    limited 10 reap keep mkdir "$work/mnt-$1" || return 1
    eval "made_$1=yes attach_$1=unknown"
    limited 90 keep keep hdiutil attach -quiet -nobrowse -noautoopen -mountpoint "$work/mnt-$1" "$work/$1.dmg" >> "$log" 2>&1
    status=$?
    # An attach that was cut short can still finish later, so its state stays unknown.
    [ $status -lt 124 ] || return 1
    eval "attach_$1=done"
    [ $status = 0 ] && mounted "$1"
}

volume_exfat=no volume_cs=no
if [ $mac = yes ]; then
    image exfat ExFAT && volume_exfat=yes
    fact volume.exfat $volume_exfat
    image cs "Case-sensitive APFS" && volume_cs=yes
    fact volume.cs $volume_cs
else
    if shm=$(limited 10 reap keep mktemp -d /dev/shm/brolga526.XXXXXX 2>> "$log"); then
        fact volume.shm yes
    else
        shm=''
        fact volume.shm no
    fi
fi
finish

# ---- host, locale and zone -----------------------------------------------------

# A file and an argument whose names are not ASCII.
: > "names/$(printf 'caf\303\251')"
argument=$(printf 'arg\303\251')

# skip_c SECTION NAME: records why a C probe's section cannot run.
skip_c() {
    if [ $compiler = yes ]; then
        skip "$1" build-failed
    else
        skip "$1" no-compiler
    fi
}

begin host
step 60 keep "$java" -XX:-UsePerfData -cp classes MacHost "$work/names" "$argument" host
finish

# host_run LABEL MODE ENV_ARGUMENT [JAVA_OPTION...]
# Runs the host probe under a setting of this script's choosing, with no other locale variables.
host_run() {
    label=$1 mode=$2 setting=$3
    shift 3
    begin "env.$label"
    step 60 clear env "$setting" "$java" -XX:-UsePerfData "$@" -cp classes MacHost "$work/names" "$argument" "$mode"
    if [ $built_settings = yes ]; then
        case $mode in
            forced | no-locale) step 30 clear env "$setting" ./mac-settings codeset ;;
            tmpdir) step 30 clear env "$setting" ./mac-settings tmpdir ;;
        esac
    fi
    finish
}
# Icelandic, so that "yes" to what was asked for is unlikely to describe the machine's own setting.
host_run lc-all-c forced LC_ALL=C
host_run lang-is-utf8 forced LANG=is_IS.UTF-8 -Dexpect.language=is -Dexpect.country=IS
host_run lang-is-latin1 forced LANG=is_IS.ISO8859-1 -Dexpect.language=is -Dexpect.country=IS
host_run no-locale no-locale PROBE526=1
host_run tz-tokyo zone TZ=Asia/Tokyo -Dexpect.zone=Asia/Tokyo
host_run tz-unknown zone TZ=Nowhere/City
host_run tz-empty zone TZ=
host_run tz-unset zone-unset -uTZ
host_run tmpdir-moved tmpdir "TMPDIR=$work/tmpdir-moved"

if [ $mac = yes ]; then
    if [ $built_settings = yes ]; then
        begin settings
        step 30 clear env -uTZ ./mac-settings settings
        finish
        begin settings.lang-is
        step 30 clear env LANG=is_IS.UTF-8 ./mac-settings settings
        finish
    else
        skip_c settings
        skip_c settings.lang-is
    fi
fi

# ---- volumes -------------------------------------------------------------------

# volume NAME FOLDER: every probe of one volume, under one locale of this script's choosing.
volume() {
    begin "copy.$1"
    step 200 clear env LANG=en_US.UTF-8 "$java" -XX:-UsePerfData -Dprobe.seconds=150 -cp classes MacCopy "$work/here" "$2"
    finish
    begin "names.$1"
    step 120 clear env LANG=en_US.UTF-8 "$java" -XX:-UsePerfData -Dprobe.seconds=90 -cp classes MacNames "$2"
    finish
    begin "attrs.$1"
    step 120 clear env LANG=en_US.UTF-8 "$java" -XX:-UsePerfData -Dprobe.seconds=90 "-Duser.home=$work/home" \
        -cp classes MacAttributes "$2"
    finish
    [ $mac = yes ] || return 0
    for probes in files copyfile; do
        eval "built=\$built_$probes"
        if [ "$built" = yes ]; then
            begin "$probes.$1"
            step 60 clear "./mac-$probes" "$2"
            finish
        else
            skip_c "$probes.$1"
        fi
    done
}

volume same "$work/here"
if [ $mac = yes ]; then
    for name in exfat cs; do
        eval "usable=\$volume_$name"
        if [ "$usable" = yes ]; then
            volume $name "$work/mnt-$name"
        else
            for kind in copy names attrs files copyfile; do
                skip "$kind.$name" no-volume
            done
        fi
    done
elif [ -n "$shm" ]; then
    volume shm "$shm"
else
    for kind in copy names attrs; do
        skip "$kind.shm" no-volume
    done
fi
