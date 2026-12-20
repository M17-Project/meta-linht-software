#!/bin/bash
# linht-update: put a new system on the running LinHT.
#
#   linht-update [--no-reboot] linht-revc-<version>-<time>.tar.gz
#   linht-update [--no-reboot] linht-image-mcm-imx93.rootfs.wic.zst
#   linht-update [--no-reboot] linht-image-mcm-imx93.rootfs.tar.zst
#
# The archive is a release or nightly package of linht-build (.tar.gz), the
# image that is in it (.wic.zst, what uuu flashes), or the root file system
# of an image build as an archive (.rootfs.tar.zst). The new system is put on
# the data partition (/home): the image as a file, whose root partition is
# mounted read-only, or the archive unpacked. The running root partition is
# then made the same as it with rsync, the kernel and the device tree are
# copied to the boot partition, and the unit reboots. linht-web starts this
# from its Update page, it also works from a shell.
#
# While it runs, linht-menu is stopped (the transmitter with it) and the
# display shows the step and that the power must stay on.
#
# What stays as it is:
# - /home: the data partition (linht-data-partition)
# - the list in KEEP below
# Everything else on the root partition is as in the new image afterwards,
# also /etc. linht-first-boot runs again on the next boot, as after a flash.
#
# There is no way back: when this is interrupted between "Installing" and the
# reboot (power, a full partition), the system is partly old and partly new
# and may not boot. Then flash the image with uuu, /home survives that too.
#
# Progress goes to stdout and to $WORK/update.log, the last state to
# $WORK/status (running, done or failed, then a text): linht-web shows both.
set -u
set -o pipefail

WORK=${LINHT_UPDATE_DIR:-/home/.linht-update}
# For tests: another root than / and the boot partition as a device or folder
ROOT=${LINHT_UPDATE_ROOT:-/}
BOOT=${LINHT_UPDATE_BOOT:-}

# Not replaced and not deleted on the root partition (rsync patterns):
# the identity of the unit and the containers of the user
KEEP=(
    /etc/machine-id
    '/etc/ssh/ssh_host_*'
    /var/lib/docker
    /var/lib/containerd
)

reboot=yes
archive=
for arg in "$@"; do
    case "$arg" in
        --no-reboot) reboot=no ;;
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
screen_start() {
    [ "$ROOT" = / ] && command -v linht-fbmsg >/dev/null || return 0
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
    [ "$ROOT" = / ] && command -v linht-fbmsg >/dev/null || return 0
    linht-fbmsg "$1" "$SCREEN_STEPS" "$2" 2>/dev/null || true
}
# the menu again, when the unit does not reboot
screen_end() {
    [ "$menu_stopped" = yes ] && systemctl start linht-menu.service
    menu_stopped=no
}

# The new system in $WORK: rootfs is the unpacked archive, or the mount point
# of the root partition in image.wic
new=$WORK/rootfs
image=$WORK/image.wic
new_remove() {
    if mountpoint -q "$new" 2>/dev/null; then
        umount "$new" || umount -l "$new"
    fi
    rm -rf "$new" "$image"
}

# The image from stdin into $image, its root partition mounted on $new.
# Sparse: the image is 4 GiB and half of it is empty.
image_mount() {
    local start sectors
    dd of="$image" bs=1M conv=sparse status=none || return 1
    # partition 2 is the root partition (linht-mcm-imx93.wks.in)
    read -r start sectors < <(partx -g -o START,SECTORS --nr 2 "$image") || return 1
    [ -n "$start" ] && [ -n "$sectors" ] || return 1
    mount -t ext4 -o ro,noload,loop,offset=$((start * 512)),sizelimit=$((sectors * 512)) "$image" "$new"
}

die() {
    echo
    echo "FAILED: $*"
    status "failed $*"
    new_remove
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
if [ "$ROOT" = / ]; then
    # The unpacked system needs about 2 GiB, the root partition has no room
    # for that beside itself
    mountpoint -q /home || die "the data partition is not mounted on /home"
fi
echo "Archive:   $archive ($(du -h "$archive" | cut -f1))"
echo "Installed: $(version_of "${ROOT%/}/etc/os-release")"

step "Unpacking"
screen_start
screen 1 "Unpacking - keep power on"
new_remove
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
echo "Update:    $(version_of "$new/etc/os-release")"

step "Installing"
screen 2 "Installing - keep power on"
excludes=()
# every mounted file system below the root: /proc, /sys, /dev, /run, /home,
# the tmpfs of /var/volatile, the mounts of running containers, ...
while read -r target; do
    [ -n "$target" ] && [ "$target" != / ] && excludes+=("--exclude=$target/*")
done < <(if [ "$ROOT" = / ]; then findmnt -rno TARGET; fi)
for p in /proc /sys /dev /run /tmp /home /media /mnt /var/volatile; do
    excludes+=("--exclude=$p/*")
done
excludes+=(--exclude=/lost+found)
for p in "${KEEP[@]}"; do
    excludes+=("--exclude=$p")
done
# -X: extended attributes, the file capabilities are in them
xattrs=
rsync --version | grep -q '[^o] xattrs' && xattrs=-X
# --checksum: an image build gives every file the same time stamp
# (reproducible builds), so a changed file of the same size looks unchanged
# to rsync unless it compares the content. Only changed files are written.
# New files are written beside the old ones and renamed, so the programs that
# are running (this script, rsync, systemd) keep their old files until the
# reboot. 24: files vanished while rsync ran, normal on a running system
rsync -aH $xattrs --checksum --numeric-ids --delete "${excludes[@]}" "$new/" "${ROOT%/}/"
rc=$?
[ $rc = 0 ] || [ $rc = 24 ] || die "rsync stopped with code $rc: the system is partly updated, run the update again"
sync

step "Installing the kernel"
screen 3 "Kernel - keep power on"
# The boot partition has the content of /boot, as wic makes it for the image
# (linht-mcm-imx93.wks.in). U-Boot loads Image and the device tree from it.
umount_boot=no
if [ -z "$BOOT" ]; then
    root_part=$(findmnt -no SOURCE /)
    disk=/dev/$(lsblk -no PKNAME "$root_part")
    case "$disk" in
        *[0-9]) BOOT=${disk}p1 ;;
        *)      BOOT=${disk}1 ;;
    esac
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
if [ "$boot_type" = vfat ]; then
    # No symbolic links on FAT: the files they point to are copied, as wic
    # does. In place and with the old files deleted first: the partition has
    # no room for an old and a new kernel.
    rsync -rtL --checksum --inplace --delete-before --modify-window=2 "$new/boot/" "$boot_dir/"
else
    rsync -a --checksum --delete "$new/boot/" "$boot_dir/"
fi
rc=$?
sync
[ "$umount_boot" = yes ] && umount "$boot_dir"
[ $rc = 0 ] || die "the kernel could not be copied to the boot partition (rsync code $rc), run the update again"

step "Cleaning up"
new_remove
sync

echo
if [ "$reboot" = yes ]; then
    echo "Done, rebooting"
    status "done rebooting"
    screen 4 "Update done"
    sleep 2
    systemctl reboot || reboot -f
else
    echo "Done. Reboot to start the new system"
    status "done reboot to start the new system"
    screen_end
fi
