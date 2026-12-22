SUMMARY = "Updates the system of a running LinHT from a root file system archive"
DESCRIPTION = "linht-update takes a package of linht-build, the wic image in \
it or the rootfs.tar.zst of an image build and writes the new system into \
the system partition that is not running (slot A or B), tells U-Boot to \
start that one (linht-boot-script in meta-linht-hardware) and reboots. The \
running system and /home (linht-data-partition) are not touched. linht-web \
starts it from its Update page."
LICENSE = "MIT"
LIC_FILES_CHKSUM = "file://${COMMON_LICENSE_DIR}/MIT;md5=0835ade698e0bcf8506ecda2f7b4f302"

SRC_URI = "file://linht-update.sh"

S = "${WORKDIR}"

do_install() {
    install -d ${D}${sbindir}
    install -m 0755 ${WORKDIR}/linht-update.sh ${D}${sbindir}/linht-update
}

FILES:${PN} = "${sbindir}/linht-update"
RDEPENDS:${PN} = "bash coreutils util-linux util-linux-blkdiscard rsync tar zstd e2fsprogs-mke2fs e2fsprogs-e2fsck e2fsprogs-resize2fs linht-data-partition"
