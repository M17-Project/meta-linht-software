#!/bin/bash
# linht-update: put a new system on the LinHT while it runs.
#
#   linht-update [--no-reboot] linht-revc-<version>-<time>.tar.gz
#   linht-update [--no-reboot] linht-image-mcm-imx93.rootfs.wic.zst
#   linht-update [--no-reboot] linht-image-mcm-imx93.rootfs.tar.zst
#   linht-update --slot
#
# The eMMC has two system partitions, slot A and slot B (linht-data-partition
# makes B on the first boot). One of them runs. This writes the new system
# into the other one and then tells U-Boot to start that one (the file
# linht-slot-b on the boot partition, read by boot.scr of linht-boot-script),
# and reboots. The running system is not changed: when this is interrupted
# before the switch, the unit starts as it was. Each update goes to the
# other slot, A to B, B to A. Flashing the image with uuu starts slot A.
#
# The archive is a release or nightly package of linht-build (.tar.gz), the
# image that is in it (.wic.zst, what uuu flashes), or the root file system
# of an image build as an archive (.rootfs.tar.zst). The new system is put on
# the data partition (/home) first: the image as a file, whose root partition
# is mounted read-only, or the archive unpacked. From there it is copied
# into the slot. linht-web starts this from its Update page, it also works
# from a shell.
#
# What the new system gets from the running one: the list in KEEP below.
# /home is the data partition and the same for both slots. Everything else
# is as in the image, also /etc. linht-first-boot runs on the first start of
# the new system, as after a flash.
#
# There is no automatic way back. The system that was running stays in its
# slot until the next update writes over it.
#
# While this runs, linht-menu is stopped (the transmitter with it) and the
# display shows the step.
#
# Progress goes to stdout and to $WORK/update.log, the last state to
# $WORK/status (running, done or failed, then a text): linht-web shows both.
#
# --slot prints the slot of the running system, a or b.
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
# identity of the unit and the containers of the user
KEEP=(
    etc/machine-id
    'etc/ssh/ssh_host_*'
    var/lib/docker
    var/lib/containerd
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
        -h|--help) sed -n '2,/^set -u/{/^set -u/d;s/^# \{0,1\}//;p}' "$0"; exit 0 ;;
        -*) echo "linht-update: unknown option $arg" >&2; exit 2 ;;
        *) archive=$arg ;;
    esac
done
[ -n "$archive" ] || { echo "usage: linht-update [--no-reboot] <package.tar.gz | image.wic.zst | rootfs.tar.zst>" >&2; exit 2; }

mkdir -p "$WORK" || exit 1
exec 9>"$WORK/lock"
flock -n 9 || { echo "linht-update: an update is already running" >&2; exit 1; }
exec > >(tee "$WORK/update.log") 2>&1

status() { echo "$*" > "$WORK/status"; }
step() { echo; echo "== $*"; status "running $*"; }

# The display of the radio. linht-fbmsg draws "Preparing LinHT! Please
# wait... Rebooting when done!", a line of ours and a bar (LinHT-utils, as
# linht-first-boot uses it). The menu owns the display and is stopped first,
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

# The new system in $WORK: rootfs is the unpacked archive, or the mount point
# of the root partition in image.wic. slot is the mount point of the slot
# that is written.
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

# The image from stdin into $image, its root partition mounted on $new.
# Sparse: the image is 4 GiB and half of it is empty.
image_mount() {
    local start sectors
    dd of="$image" bs=1M conv=sparse status=none || return 1
    # partition 2 is the system (linht-mcm-imx93.wks.in)
    read -r start sectors < <(partx -g -o START,SECTORS --nr 2 "$image") || return 1
    [ -n "$start" ] && [ -n "$sectors" ] || return 1
    mount -t ext4 -o ro,noload,loop,offset=$((start * 512)),sizelimit=$((sectors * 512)) "$image" "$new"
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

step "Unpacking"
screen_start
screen 1 "Unpacking"
work_remove
mkdir "$new" || die "cannot create $new"
case "$archive" in
    *.tar.gz|*.tgz)
        # a package of linht-build: the image is one of its files, unpacked as
        # it is read, without a copy of the compressed image on /home
        tar -xzOf "$archive" --wildcards '*.rootfs.wic.zst' | zstd -dc | image_mount \
            || die "no image (.rootfs.wic.zst) could be unpacked from the package (not a LinHT package, damaged upload, or /home is full)"
        ;;
    *.wic.zst)
        zstd -dc "$archive" | image_mount \
            || die "the image could not be unpacked (damaged upload, or /home is full)"
        ;;
    *)
        tar --zstd -xpf "$archive" -C "$new" --numeric-owner --xattrs --xattrs-include='*' \
            || die "the archive could not be unpacked (damaged upload, or /home is full)"
        ;;
esac
for f in etc/os-release bin/sh boot/Image; do
    [ -e "$new/$f" ] || [ -L "$new/$f" ] || die "this is not a LinHT root file system: no /$f in the archive"
done
ls "$new"/boot/*.dtb >/dev/null 2>&1 || die "this is not a LinHT root file system: no device tree in /boot"
# without it U-Boot starts the kernel of the boot partition with slot A
[ -e "$new/boot/boot.scr" ] || die "this system is from before the two slots (no /boot/boot.scr): it can only be flashed with uuu"
echo "Update:    $(version_of "$new/etc/os-release")"

step "Writing slot $TARGET_SLOT"
screen 2 "Writing system $TARGET_SLOT"
# -X: extended attributes, the file capabilities are in them
xattrs=
rsync --version | grep -q '[^o] xattrs' && xattrs=-X
# The label is the one wic gives slot A
mkfs.ext4 -q -F -L root "$target" || die "slot $TARGET_SLOT could not be formatted"
mkdir -p "$slot_dir"
mount -t ext4 "$target" "$slot_dir" || die "slot $TARGET_SLOT could not be mounted"
rsync -aH $xattrs --numeric-ids --exclude=/lost+found "$new/" "$slot_dir/" \
    || die "the system could not be copied into slot $TARGET_SLOT"

# From the running system. The containers can be large: they must fit into
# the slot beside the system, and Docker must not write while they are read.
keep=()
for p in "${KEEP[@]}"; do
    # shellcheck disable=SC2086  # the patterns are meant to be expanded
    for f in ${ROOT%/}/$p; do
        [ -e "$f" ] && keep+=("${f#"${ROOT%/}"/}")
    done
done
if [ ${#keep[@]} -gt 0 ]; then
    need=$(cd "${ROOT%/}/" && du -skc "${keep[@]}" 2>/dev/null | tail -n1 | cut -f1)
    free=$(df -k --output=avail "$slot_dir" | tail -n1)
    # 16 MiB stay free in the slot
    [ "$need" -lt "$((free - 16384))" ] \
        || die "the data kept from the running system ($((need / 1024)) MiB, mostly /var/lib/docker) does not fit into slot $TARGET_SLOT ($((free / 1024)) MiB free): remove containers or images first"
    if [ -z "$TEST_TARGET" ]; then
        systemctl stop docker.socket docker.service containerd.service 2>/dev/null
    fi
    (cd "${ROOT%/}/" && rsync -aHR $xattrs --numeric-ids "${keep[@]}" "$slot_dir/") \
        || die "the data kept from the running system could not be copied into slot $TARGET_SLOT"
fi
[ -e "$slot_dir/boot/Image" ] || [ -L "$slot_dir/boot/Image" ] || die "slot $TARGET_SLOT has no kernel after the copy"
sync
umount "$slot_dir" || die "slot $TARGET_SLOT could not be unmounted"

step "Switching to slot $TARGET_SLOT"
screen 3 "Switching to system $TARGET_SLOT"
# The boot partition has the content of /boot, as wic makes it for the image
# (linht-mcm-imx93.wks.in): boot.scr, and a kernel that is only started when
# no slot can be. Then the file that chooses the slot.
if [ -z "$BOOT" ]; then
    BOOT=${part_prefix}1
fi
if [ -d "$BOOT" ]; then
    boot_dir=$BOOT
    boot_type=$(findmnt -no FSTYPE -T "$boot_dir")
else
    [ -b "$BOOT" ] || die "no boot partition $BOOT"
    boot_type=$(blkid -p -o value -s TYPE "$BOOT")
    [ "$(blkid -p -o value -s LABEL "$BOOT")" = boot ] || die "$BOOT is not the boot partition (label is not boot)"
    boot_dir=$(findmnt -nro TARGET -S "$BOOT" | head -n1)
    if [ -z "$boot_dir" ]; then
        boot_dir=/run/linht-update-boot
        mkdir -p "$boot_dir"
        mount "$BOOT" "$boot_dir" || die "cannot mount $BOOT"
        umount_boot=yes
    fi
fi
# --checksum: an image build gives every file the same time stamp
# (reproducible builds), so a changed file of the same size looks unchanged
# to rsync unless it compares the content. Only changed files are written.
if [ "$boot_type" = vfat ]; then
    # No symbolic links on FAT: the files they point to are copied, as wic
    # does. In place and with the old files deleted first: the partition has
    # no room for an old and a new kernel.
    rsync -rtL --checksum --inplace --delete-before --modify-window=2 --exclude="/$SLOT_FILE" "$new/boot/" "$boot_dir/"
else
    rsync -a --checksum --delete --exclude="/$SLOT_FILE" "$new/boot/" "$boot_dir/"
fi
rc=$?
sync
[ $rc = 0 ] || die "the boot partition could not be updated (rsync code $rc): slot $SLOT still starts, run the update again"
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
