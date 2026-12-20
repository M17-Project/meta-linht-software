#!/bin/bash
# The data partition of the LinHT, mounted on /home (home.mount).
#
# The image has no such partition: it ends with the root partition, which has
# a fixed size. This script runs on every boot before /home is mounted and
# makes sure the partition is there:
#
# - no partition named linht-data: add one from the end of the root partition
#   to the end of the eMMC
# - no ext4 with the label linht-data in it: format it and copy the /home of
#   the image into it
# - otherwise: nothing. This is also the case after the image was flashed
#   again with uuu, which writes a new partition table without the partition:
#   it is added at the same place and the file system in it is found. So the
#   data survives a flash. For an empty /home: mkfs.ext4 the partition by
#   hand, the next boot fills it.
#
# Reads the partition table from the eMMC, not from udev, which has not seen
# the devices yet when this runs.
#
# When the partition is there, the script leaves $READY on the root
# partition, and the service is not started while that file exists (its
# ConditionPathExists): the check costs no boot time then. A flash and
# linht-update both bring a root partition without the file, so the next
# boot checks again.
set -eu

NAME=linht-data
READY=/var/lib/linht-data-partition/ready

ready() {
    [ -n "${LINHT_DATA_DISK:-}" ] && return 0
    mkdir -p "${READY%/*}" && : > "$READY" || log "cannot write $READY, checking again on the next boot"
}

log() { echo "linht-data-partition: $*"; }
die() { log "$*" >&2; exit 1; }

# LINHT_DATA_DISK: for tests on a loop device. On the unit it is the disk of
# the root partition.
if [ -n "${LINHT_DATA_DISK:-}" ]; then
    disk=$LINHT_DATA_DISK
else
    root_part=$(findmnt -no SOURCE /)
    [ -b "$root_part" ] || die "cannot find the root partition ($root_part)"
    disk=/dev/$(lsblk -no PKNAME "$root_part")
fi
[ -b "$disk" ] || die "cannot find the disk ($disk)"
disk_name=${disk##*/}

# number of the partition with our name, empty if there is none
part_nr() {
    partx -g -o NR,NAME "$disk" | awk -v n="$NAME" '$2 == n || $2 == "\"" n "\"" { print $1; exit }'
}

nr=$(part_nr)
if [ -z "$nr" ]; then
    log "no $NAME partition on $disk, adding it"
    # The image is smaller than the eMMC: move the backup GPT to the real end
    # so the free space behind the root partition can be used
    sfdisk --no-reread --relocate gpt-bak-std "$disk"
    # never wipe: after a flash the old file system is in the new partition
    echo "type=L, name=$NAME" | sfdisk --no-reread --wipe never --wipe-partitions never --append "$disk"
    # the disk is in use, so tell the kernel about the new partition only
    nr=$(part_nr)
    [ -n "$nr" ] || die "the partition was not added"
    partx -a --nr "$nr" "$disk" 2>/dev/null || partx -u --nr "$nr" "$disk"
fi

case "$disk_name" in
    *[0-9]) part=${disk}p$nr ;;
    *)      part=$disk$nr ;;
esac
for _ in 1 2 3 4 5 6 7 8 9 10; do
    [ -b "$part" ] && break
    sleep 0.2
done
[ -b "$part" ] || die "$part did not appear"

type=$(blkid -p -o value -s TYPE "$part" 2>/dev/null || true)
label=$(blkid -p -o value -s LABEL "$part" 2>/dev/null || true)
if [ "$type" = ext4 ] && [ "$label" = "$NAME" ]; then
    ready
    exit 0
fi

log "no $NAME file system in $part (found: ${type:-nothing}), formatting"
mkfs.ext4 -q -F -L "$NAME" "$part"
mnt=$(mktemp -d /run/linht-data.XXXXXX)
mount -t ext4 "$part" "$mnt"
# /home is still the one of the root partition here
cp -a /home/. "$mnt"/
umount "$mnt"
rmdir "$mnt"
log "$part is ready"
ready
