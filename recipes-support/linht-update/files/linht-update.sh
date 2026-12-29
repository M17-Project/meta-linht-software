#!/bin/bash
# linht-update: put a new system on the LinHT while it runs.
#
#   linht-update [--no-reboot] linht-revc-<version>-<time>.tar.gz (or .tar)
#   linht-update [--no-reboot] linht-image-mcm-imx93.rootfs.wic.zst
#   linht-update [--no-reboot] linht-image-mcm-imx93.rootfs.tar.zst
#   linht-update --slot
#   linht-update --boot-ok | --boot-watch
#
# The eMMC has two system partitions, slot A and slot B (linht-data-partition
# makes B on the first boot). One of them runs. This writes the new system
# into the other one and then tells U-Boot to start that one (the file
# linht-slot-b on the boot partition, read by boot.scr of linht-boot-script),
# and reboots. The running system is not changed: when this is interrupted
# before the switch, the unit starts as it was. Each update goes to the
# other slot, A to B, B to A. Flashing the image with uuu starts slot A.
#
# The archive is a release or nightly package of linht-build (.tar.gz, or
# .tar), the image that is in it (.wic.zst, what uuu flashes), or the root
# file system of an image build as an archive (.rootfs.tar.zst).
#
# From an image, the root partition goes into the slot as it is unpacked, in
# one pass and block by block: the slot is trimmed first, and when it then
# reads back as zeros only the blocks that are not zero are written (about 2
# of the 4 GiB). The file system is checked, made as large as the slot, and
# then gets the files of KEEP. This took 41 s from a .tar.gz on a LinHT
# (61 s without the trim, and 99 s for unpacking the image onto /home and
# copying it file by file, as it was done before, 2026-12-22). Both slots then
# have the file system UUID of the image: the system is mounted by its
# partition (root= of boot.scr, /dev/root), not by UUID.
#
# A root file system archive is unpacked on the data partition (/home) and
# copied into the newly made file system of the slot.
#
# linht-web starts this from its Update page, it also works from a shell.
#
# What the new system gets from the running one: the list in KEEP below.
# /home is the data partition and the same for both slots, the containers of
# Docker are there too (linht-docker-data). Everything else
# is as in the image, also /etc. The mixer state is not kept: at the first
# start of the new system linht-audio-defaults sets the codec up again, as
# after a flash.
#
# The new system is on trial (linht_try and linht_tries in U-Boot's
# environment, boot.scr of linht-boot-script counts its starts). When it does
# not come up three times, U-Boot starts the slot that ran before, and that
# one is kept: linht-boot-ok.service (--boot-ok) makes it the slot to start
# again, and the update status says so. --boot-ok, when the system is up:
# the trial is over. --boot-watch: a system on trial that is not up after 5
# minutes is restarted, so that it counts as a start that did not work. The
# system that was running stays in its slot until the next update writes
# over it.
#
# While this runs, linht-menu is stopped (the transmitter with it) and the
# display shows the step.
#
# Progress goes to stdout and to $WORK/update.log, the last state to
# $WORK/status (running, done or failed, then a text): linht-web shows both.
#
# --slot prints the slot of the running system, a or b.
#
# The way back was tried on a LinHT (2026-12-22): see linht-boot-script.
set -u
set -o pipefail

WORK=${LINHT_UPDATE_DIR:-/home/.linht-update}
SLOT_FILE=linht-slot-b
SLOT_B_NAME=linht-root-b

# For tests, without an eMMC: the slot to write (a device or an image file),
# the folder of the boot partition, and the root the KEEP list is read from
TEST_TARGET=${LINHT_UPDATE_TARGET:-}
BOOT=${LINHT_UPDATE_BOOT:-}
ROOT=${LINHT_UPDATE_ROOT:-/}

# Copied from the running system into the new one (paths below /): the
# identity of the unit, and what belongs to its user. The programs take their
# defaults for settings that are new in this version.
KEEP=(
    etc/machine-id
    'etc/ssh/ssh_host_*'
    usr/share/linht/settings.yaml # Setup, and the calibration (rf:)
    var/lib/linht                 # DPD calibration, M17 key, messages, ringtones, pictures
    var/lib/linht-fart            # FART: its configuration and the station key
    var/lib/fart-field            # FART's field logger: the logs
    var/lib/fart-ftest            # FART's field test: the results
    var/lib/fart-patest           # FART's PA test: the results
    var/lib/linht-chargerd        # the learned capacity of the battery
)

# The eMMC: the disk of the running system, the slot that runs and the
# partition of the other one. Slot A is partition 2, slot B partition 3, as
# in boot.scr.
slots() {
    local root_part
    root_part=$(findmnt -no SOURCE /) || return 1
    disk=/dev/$(lsblk -no PKNAME "$root_part") || return 1
    case "$disk" in
        *[0-9]) part_prefix=${disk}p ;;
        *)      part_prefix=$disk ;;
    esac
    case "${root_part#"$part_prefix"}" in
        2) slot=a; target_slot=b; target=${part_prefix}3 ;;
        3) slot=b; target_slot=a; target=${part_prefix}2 ;;
        *) return 1 ;;
    esac
}

# The boot partition: mounted (where it already is, or on its own place) in
# boot_dir. umount_boot says that it has to be unmounted again.
boot_mount() {
    if [ -z "$BOOT" ]; then
        BOOT=${part_prefix}1
    fi
    if [ -d "$BOOT" ]; then
        boot_dir=$BOOT
        boot_type=$(findmnt -no FSTYPE -T "$boot_dir")
        return 0
    fi
    [ -b "$BOOT" ] || return 1
    boot_type=$(blkid -p -o value -s TYPE "$BOOT")
    [ "$(blkid -p -o value -s LABEL "$BOOT")" = boot ] || return 1
    boot_dir=$(findmnt -nro TARGET -S "$BOOT" | head -n1)
    if [ -z "$boot_dir" ]; then
        boot_dir=/run/linht-update-boot
        mkdir -p "$boot_dir"
        mount "$BOOT" "$boot_dir" || return 1
        umount_boot=yes
    fi
}

env_get() { fw_printenv -n "$1" 2>/dev/null; }
cmdline_has() { grep -qw "$1" /proc/cmdline; }

# --boot-ok: the system is up. On trial: the trial is over. Started by U-Boot
# after a slot on trial did not come up (linht.fallback=1): this slot is the
# one to start from now on.
boot_ok() {
    local status_file=$WORK/status try
    slots || return 1
    SLOT=$(echo "$slot" | tr ab AB)
    if cmdline_has linht.fallback=1; then
        boot_dir=; umount_boot=no
        boot_mount || { echo "linht-update: no boot partition" >&2; return 1; }
        if [ "$slot" = b ]; then
            : > "$boot_dir/$SLOT_FILE"
        else
            rm -f "$boot_dir/$SLOT_FILE"
        fi
        sync
        [ "$umount_boot" = yes ] && umount "$boot_dir"
        fw_setenv linht_bad ""
        mkdir -p "$WORK"
        echo "failed the new system did not start, slot $SLOT runs as before" > "$status_file"
        echo "linht-update: the new system did not start three times, back on slot $SLOT"
        return 0
    fi
    try=$(env_get linht_try)
    if [ -n "$try" ] && [ "$try" = "$slot" ]; then
        # up is when the menu runs
        local i
        for i in $(seq 60); do
            systemctl is-active --quiet linht-menu.service && break
            sleep 1
        done
        systemctl is-active --quiet linht-menu.service \
            || { echo "linht-update: slot $SLOT on trial, the menu does not run" >&2; return 1; }
        fw_setenv linht_try "" && fw_setenv linht_tries ""
        echo "linht-update: slot $SLOT started, the update is done"
    fi
    return 0
}

# --boot-watch: on trial, not up after 5 minutes: a restart, which U-Boot
# counts
boot_watch() {
    local try
    slots || return 1
    try=$(env_get linht_try)
    [ -n "$try" ] && [ "$try" = "$slot" ] || return 0
    sleep 300
    try=$(env_get linht_try)
    [ -n "$try" ] && [ "$try" = "$slot" ] || return 0
    echo "linht-update: slot $slot on trial is not up after 5 minutes, restarting"
    systemctl reboot || reboot -f
}

reboot=yes
archive=
for arg in "$@"; do
    case "$arg" in
        --no-reboot) reboot=no ;;
        --slot)
            slots || { echo "linht-update: the running system is in no slot" >&2; exit 1; }
            echo "$slot"
            exit 0
            ;;
        --boot-ok) boot_ok; exit $? ;;
        --boot-watch) boot_watch; exit $? ;;
        -h|--help) sed -n '2,/^set -u/{/^set -u/d;s/^# \{0,1\}//;p}' "$0"; exit 0 ;;
        -*) echo "linht-update: unknown option $arg" >&2; exit 2 ;;
        *) archive=$arg ;;
    esac
done
[ -n "$archive" ] || { echo "usage: linht-update [--no-reboot] <package.tar.gz | package.tar | image.wic.zst | rootfs.tar.zst>" >&2; exit 2; }

mkdir -p "$WORK" || exit 1
exec 9>"$WORK/lock"
flock -n 9 || { echo "linht-update: an update is already running" >&2; exit 1; }
exec > >(tee "$WORK/update.log") 2>&1

status() { echo "$*" > "$WORK/status"; }
step() { echo; echo "== $*"; status "running $*"; }

# The display of the radio. linht-fbmsg draws "Preparing LinHT! Please
# wait... Rebooting when done!", a line of ours and a bar (LinHT-utils).
# The menu owns the display and is stopped first,
# which also ends what it started and switches the transmitter off (its
# ExecStopPost). It may have dimmed the backlight to nothing: full on, with
# the PWM the menu uses (LCD_PWM, channel 3 of 424e0000.pwm, period 50 us).
SCREEN_STEPS=4
menu_stopped=no
on_unit() { [ -z "$TEST_TARGET" ] && command -v linht-fbmsg >/dev/null; }
screen_start() {
    on_unit || return 0
    if systemctl is-active --quiet linht-menu.service; then
        systemctl stop linht-menu.service && menu_stopped=yes
    fi
    local chip
    for chip in /sys/class/pwm/pwmchip*; do
        [ "$(basename "$(readlink -f "$chip/device")")" = 424e0000.pwm ] || continue
        [ -d "$chip/pwm3" ] || echo 3 > "$chip/export"
        echo 50000 > "$chip/pwm3/period"
        echo 50000 > "$chip/pwm3/duty_cycle"
        echo 1 > "$chip/pwm3/enable"
    done 2>/dev/null
}
# screen STEP TEXT (26 characters fit)
screen() {
    on_unit || return 0
    linht-fbmsg "$1" "$SCREEN_STEPS" "$2" 2>/dev/null || true
}
# the menu again, when the unit does not reboot
screen_end() {
    [ "$menu_stopped" = yes ] && systemctl start linht-menu.service
    menu_stopped=no
}

# The new system in $WORK: rootfs is the unpacked root file system archive
# (an image goes straight into the slot, image.wic is what earlier versions
# left). slot is the mount point of the slot that is written.
new=$WORK/rootfs
image=$WORK/image.wic
slot_dir=$WORK/slot
unmount() {
    if mountpoint -q "$1" 2>/dev/null; then
        umount "$1" || umount -l "$1"
    fi
}
work_remove() {
    unmount "$slot_dir"
    unmount "$new"
    # only an empty folder: if the slot could not be unmounted, leave it
    rmdir "$slot_dir" 2>/dev/null
    rm -rf "$new" "$image"
}

# The image of the archive (a package or the .wic.zst), unpacked to stdout
image_stream() {
    case "$archive" in
        *.tar.gz|*.tgz) tar -xzOf "$archive" --wildcards '*.rootfs.wic.zst' | zstd -dc ;;
        *.tar)          tar -xOf "$archive" --wildcards '*.rootfs.wic.zst' | zstd -dc ;;
        *)              zstd -dc "$archive" ;;
    esac
}

# The root partition of the image, from the GPT in its first MiB ($1): its
# start and its size in sectors of 512 bytes. Partition 2 is the system
# (linht-mcm-imx93.wks.in), its entry is the second one.
u64() { od -An -t u8 -j "$2" -N 8 "$1" | tr -d ' '; }
u32() { od -An -t u4 -j "$2" -N 4 "$1" | tr -d ' '; }
gpt_root() {
    local f=$1 lba esz e first last
    [ "$(dd if="$f" bs=1 skip=512 count=8 status=none)" = "EFI PART" ] || return 1
    lba=$(u64 "$f" $((512 + 72)))
    esz=$(u32 "$f" $((512 + 84)))
    e=$((lba * 512 + esz))
    first=$(u64 "$f" $((e + 32)))
    last=$(u64 "$f" $((e + 40)))
    [ -n "$first" ] && [ -n "$last" ] && [ "$last" -gt "$first" ] || return 1
    echo "$first $((last - first + 1))"
}

# Does the slot read back as zeros (after the trim)? 1 MiB at 8 places
reads_zero() {
    local size=$1 i n
    for i in 0 1 2 3 4 5 6 7; do
        n=$(dd if="$target" bs=1M skip=$((size / 1048576 * i / 8)) count=1 iflag=direct status=none \
            | tr -d '\000' | wc -c)
        [ "$n" = 0 ] || return 1
    done
}

# The root partition of the image into the slot, then checked and made as
# large as the slot
image_to_slot() {
    local start sectors bytes size sparse=
    image_stream 2>/dev/null | head -c 1048576 > "$WORK/gpt.bin"
    read -r start sectors < <(gpt_root "$WORK/gpt.bin") \
        || die "the image has no partition table (not a LinHT image, or a damaged upload)"
    rm -f "$WORK/gpt.bin"
    bytes=$((sectors * 512))
    if [ -b "$target" ]; then
        size=$(blockdev --getsize64 "$target")
        if blkdiscard -f "$target" 2>/dev/null && reads_zero "$size"; then
            sparse=conv=sparse
        fi
    else
        size=$(stat -c %s "$target")
        truncate -s 0 "$target" && truncate -s "$size" "$target" && sparse=conv=sparse
    fi
    [ "$bytes" -le "$size" ] || die "the system of the image ($bytes bytes) is larger than slot $TARGET_SLOT ($size bytes)"
    echo "Root:      $((bytes / 1048576)) MiB at sector $start, into $((size / 1048576)) MiB${sparse:+, only what is not zero}"
    # buffered, and one sync at the end: the kernel sorts the writes (direct
    # writes took 40 s instead of 28)
    # what is behind the root partition (the backup GPT) is read to the end:
    # with dd gone, zstd got SIGPIPE on its last few KiB now and then, and the
    # update failed
    image_stream | {
        dd iflag=skip_bytes,count_bytes,fullblock skip=$((start * 512)) count="$bytes" \
            bs=4M of="$target" $sparse status=none || exit 1
        cat > /dev/null
    } || die "the image could not be written into slot $TARGET_SLOT (damaged upload?): slot $SLOT still starts"
    sync
    e2fsck -fy "$target" >/dev/null 2>&1
    [ $? -le 1 ] || die "the file system in slot $TARGET_SLOT has errors after writing: slot $SLOT still starts"
    if [ "$bytes" -lt "$size" ]; then
        resize2fs "$target" >/dev/null 2>&1 || die "the file system in slot $TARGET_SLOT could not be made as large as the slot"
    fi
}

boot_dir=
umount_boot=no
die() {
    echo
    echo "FAILED: $*"
    status "failed $*"
    [ "$umount_boot" = yes ] && umount "$boot_dir"
    work_remove
    screen_end
    exit 1
}
version_of() {
    # IMAGE_VERSION is the LinHT version (meta-linht-software, os-release)
    ( . "$1" 2>/dev/null; echo "${IMAGE_VERSION:-${VERSION_ID:-unknown}}" )
}

echo "linht-update $(date -u +%Y-%m-%dT%H:%M:%SZ)"
status "running Checking"
[ "$(id -u)" = 0 ] || die "must run as root"
[ -f "$archive" ] || die "no such file: $archive"
archive=$(readlink -f "$archive")
if [ -n "$TEST_TARGET" ]; then
    slot=a; target_slot=b; target=$TEST_TARGET
else
    # The image as a file needs about 2 GiB, the root partition has no room
    # for that
    mountpoint -q /home || die "the data partition is not mounted on /home"
    slots || die "the running system is in neither slot A nor slot B"
    [ -b "$target" ] || die "no partition for slot $target_slot ($target)"
    b_name=$(partx -g -o NAME --nr 3 "$disk" | tr -d '" ')
    [ "$b_name" = "$SLOT_B_NAME" ] \
        || die "this unit has no second system partition (slot B): flash a current image with uuu once"
    [ -z "$(findmnt -nro TARGET -S "$target")" ] || die "slot $target_slot ($target) is mounted"
fi
SLOT=$(echo "$slot" | tr ab AB)
TARGET_SLOT=$(echo "$target_slot" | tr ab AB)
echo "Archive:   $archive ($(du -h "$archive" | cut -f1))"
echo "Running:   slot $SLOT, $(version_of "${ROOT%/}/etc/os-release")"
echo "Writing:   slot $TARGET_SLOT ($target)"

case "$archive" in
    *.tar.gz|*.tgz|*.tar|*.wic.zst) from_image=yes ;;
    *) from_image=no ;;
esac
screen_start
work_remove
# -X: extended attributes, the file capabilities are in them
xattrs=
rsync --version | grep -q '[^o] xattrs' && xattrs=-X
if [ "$from_image" = yes ]; then
    # the image straight into the slot, nothing on /home
    step "Writing slot $TARGET_SLOT"
    screen 1 "Writing system $TARGET_SLOT"
    image_to_slot
    mkdir -p "$slot_dir"
    mount -t ext4 "$target" "$slot_dir" || die "slot $TARGET_SLOT could not be mounted"
    sys=$slot_dir
else
    step "Unpacking"
    screen 1 "Unpacking"
    mkdir "$new" || die "cannot create $new"
    tar --zstd -xpf "$archive" -C "$new" --numeric-owner --xattrs --xattrs-include='*' \
        || die "the archive could not be unpacked (damaged upload, or /home is full)"
    sys=$new
fi
for f in etc/os-release bin/sh boot/Image; do
    [ -e "$sys/$f" ] || [ -L "$sys/$f" ] || die "this is not a LinHT root file system: no /$f in the archive"
done
ls "$sys"/boot/*.dtb >/dev/null 2>&1 || die "this is not a LinHT root file system: no device tree in /boot"
# without it U-Boot starts the kernel of the boot partition with slot A
[ -e "$sys/boot/boot.scr" ] || die "this system is from before the two slots (no /boot/boot.scr): it can only be flashed with uuu"
echo "Update:    $(version_of "$sys/etc/os-release")"

if [ "$from_image" = no ]; then
    step "Writing slot $TARGET_SLOT"
    screen 2 "Writing system $TARGET_SLOT"
    # The label is the one wic gives slot A
    mkfs.ext4 -q -F -L root "$target" || die "slot $TARGET_SLOT could not be formatted"
    mkdir -p "$slot_dir"
    mount -t ext4 "$target" "$slot_dir" || die "slot $TARGET_SLOT could not be mounted"
    rsync -aH $xattrs --numeric-ids --exclude=/lost+found "$new/" "$slot_dir/" \
        || die "the system could not be copied into slot $TARGET_SLOT"
fi

# From the running system
keep=()
for p in "${KEEP[@]}"; do
    # shellcheck disable=SC2086  # the patterns are meant to be expanded
    for f in ${ROOT%/}/$p; do
        [ -e "$f" ] && keep+=("${f#"${ROOT%/}"/}")
    done
done
if [ ${#keep[@]} -gt 0 ]; then
    (cd "${ROOT%/}/" && rsync -aHR $xattrs --numeric-ids "${keep[@]}" "$slot_dir/") \
        || die "the data kept from the running system could not be copied into slot $TARGET_SLOT"
fi
[ -e "$slot_dir/boot/Image" ] || [ -L "$slot_dir/boot/Image" ] || die "slot $TARGET_SLOT has no kernel after the copy"
sync

step "Switching to slot $TARGET_SLOT"
screen 3 "Switching to system $TARGET_SLOT"
# The boot partition has the content of /boot, as wic makes it for the image
# (linht-mcm-imx93.wks.in): boot.scr, and a kernel that is only started when
# no slot can be. Then the file that chooses the slot.
boot_mount || die "no boot partition (${BOOT:-${part_prefix}1}: not there, not labelled boot, or it cannot be mounted)"
# --checksum: an image build gives every file the same time stamp
# (reproducible builds), so a changed file of the same size looks unchanged
# to rsync unless it compares the content. Only changed files are written.
if [ "$boot_type" = vfat ]; then
    # No symbolic links on FAT: the files they point to are copied, as wic
    # does. In place and with the old files deleted first: the partition has
    # no room for an old and a new kernel.
    rsync -rtL --checksum --inplace --delete-before --modify-window=2 --exclude="/$SLOT_FILE" "$sys/boot/" "$boot_dir/"
else
    rsync -a --checksum --delete --exclude="/$SLOT_FILE" "$sys/boot/" "$boot_dir/"
fi
rc=$?
sync
umount "$slot_dir" || die "slot $TARGET_SLOT could not be unmounted"
[ $rc = 0 ] || die "the boot partition could not be updated (rsync code $rc): slot $SLOT still starts, run the update again"
# the trial: U-Boot counts the starts of the new system (boot.scr) and goes
# back to this slot after three that did not come up
if [ -z "$TEST_TARGET" ]; then
    fw_setenv linht_try "$target_slot" && fw_setenv linht_tries 0 && fw_setenv linht_bad "" \
        || echo "warning: the trial could not be set in U-Boot's environment, no way back if it does not start"
fi
# the switch: from here the next start is the new system
if [ "$target_slot" = b ]; then
    : > "$boot_dir/$SLOT_FILE" || die "the slot could not be switched: slot $SLOT still starts"
else
    rm -f "$boot_dir/$SLOT_FILE" || die "the slot could not be switched: slot $SLOT still starts"
fi
sync
if [ "$umount_boot" = yes ]; then
    umount "$boot_dir"
    umount_boot=no
fi

step "Cleaning up"
work_remove
sync

echo
if [ "$reboot" = yes ]; then
    echo "Done, rebooting into slot $TARGET_SLOT"
    status "done rebooting into slot $TARGET_SLOT"
    screen 4 "Update done"
    sleep 2
    systemctl reboot || reboot -f
else
    echo "Done. Reboot to start the new system in slot $TARGET_SLOT"
    status "done reboot to start slot $TARGET_SLOT"
    screen_end
fi
