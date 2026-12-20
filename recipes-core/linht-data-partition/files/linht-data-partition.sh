#!/bin/bash
# The partitions the LinHT adds to its eMMC on the first boot.
#
# The image has the boot partition (1) and one system partition (2, slot A)
# of a fixed size. This script adds, behind them:
#
#   3  linht-root-b  slot B, as large as slot A. Empty until the first
#                    linht-update, which writes a new system into the slot
#                    that is not running and switches to it
#   4  linht-data    the rest of the eMMC, mounted on /home (home.mount)
#
# It runs before /home is mounted and makes sure both are there:
#
# - a partition is missing: add it. The numbers matter, U-Boot's boot.scr
#   (linht-boot-script) starts slot B from partition 3
# - no ext4 with the label linht-data in the data partition: format it and
#   copy the /home of the image into it
# - otherwise: nothing. This is also the case after the image was flashed
#   again with uuu, which writes a new partition table without the two: they
#   are added at the same places and the file system of /home is found. So
#   the data survives a flash. For an empty /home: mkfs.ext4 the partition by
#   hand, the next boot fills it.
#
# Reads the partition table from the eMMC, not from udev, which has not seen
# the devices yet when this runs.
#
# When all is there, the script leaves $READY on the root partition, and the
# service is not started while that file exists (its ConditionPathExists):
# the check costs no boot time then. A flash and linht-update both bring a
# root partition without the file, so the next boot checks again.
set -eu

DATA=linht-data
SLOT_B=linht-root-b
SLOT_B_NR=3
READY=/var/lib/linht-data-partition/ready

log() { echo "linht-data-partition: $*"; }
die() { log "$*" >&2; exit 1; }

ready() {
    [ -n "${LINHT_DATA_DISK:-}" ] && return 0
    mkdir -p "${READY%/*}" && : > "$READY" || log "cannot write $READY, checking again on the next boot"
}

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

# number of the partition with a name, empty if there is none
part_nr() {
    partx -g -o NR,NAME "$disk" | awk -v n="$1" '$2 == n || $2 == "\"" n "\"" { print $1; exit }'
}
# device of a partition number
part_dev() {
    case "$disk_name" in
        *[0-9]) echo "${disk}p$1" ;;
        *)      echo "$disk$1" ;;
    esac
}
# add a partition behind the last one: add NAME [SECTORS], the rest of the
# disk without SECTORS. Prints nothing, the number is asked with part_nr.
add() {
    local spec="type=L, name=$1" nr
    [ -n "${2:-}" ] && spec="size=$2, $spec"
    log "no $1 partition on $disk, adding it"
    # never wipe: after a flash the old file system is in the new partition
    echo "$spec" | sfdisk --no-reread --wipe never --wipe-partitions never --append "$disk"
    nr=$(part_nr "$1")
    [ -n "$nr" ] || die "the partition $1 was not added"
    # the disk is in use, so tell the kernel about the new partition only
    partx -a --nr "$nr" "$disk" 2>/dev/null || partx -u --nr "$nr" "$disk"
}

b_nr=$(part_nr "$SLOT_B")
data_nr=$(part_nr "$DATA")
if [ -z "$b_nr" ] || [ -z "$data_nr" ]; then
    # The image is smaller than the eMMC: move the backup GPT to the real end
    # so the free space behind the system partition can be used
    sfdisk --no-reread --relocate gpt-bak-std "$disk"
fi
if [ -z "$b_nr" ]; then
    if [ -n "$data_nr" ]; then
        # flashed before there were slots: /home is directly behind slot A
        log "no room for slot B: this unit has the layout without it. It works, but linht-update needs the image flashed once with uuu"
    else
        add "$SLOT_B" "$(partx -g -o SECTORS --nr 2 "$disk" | tr -d ' ')"
        b_nr=$(part_nr "$SLOT_B")
        [ "$b_nr" = "$SLOT_B_NR" ] || die "slot B is partition $b_nr, boot.scr expects $SLOT_B_NR"
    fi
fi
if [ -z "$data_nr" ]; then
    add "$DATA"
    data_nr=$(part_nr "$DATA")
fi

part=$(part_dev "$data_nr")
for _ in 1 2 3 4 5 6 7 8 9 10; do
    [ -b "$part" ] && break
    sleep 0.2
done
[ -b "$part" ] || die "$part did not appear"

type=$(blkid -p -o value -s TYPE "$part" 2>/dev/null || true)
label=$(blkid -p -o value -s LABEL "$part" 2>/dev/null || true)
if [ "$type" = ext4 ] && [ "$label" = "$DATA" ]; then
    ready
    exit 0
fi

log "no $DATA file system in $part (found: ${type:-nothing}), formatting"
mkfs.ext4 -q -F -L "$DATA" "$part"
mnt=$(mktemp -d /run/linht-data.XXXXXX)
mount -t ext4 "$part" "$mnt"
# /home is still the one of the root partition here
cp -a /home/. "$mnt"/
umount "$mnt"
rmdir "$mnt"
log "$part is ready"
ready
