SUMMARY = "Updates the system of a running LinHT from a root file system archive"
DESCRIPTION = "linht-update takes a package of linht-build, the wic image in \
it or the rootfs.tar.zst of an image build, puts the new system on the data \
partition, makes the root partition the same with rsync, copies the kernel \
to the boot partition and reboots. /home (linht-data-partition) is \
not touched. linht-web starts it from its Update page."
LICENSE = "MIT"
LIC_FILES_CHKSUM = "file://${COMMON_LICENSE_DIR}/MIT;md5=0835ade698e0bcf8506ecda2f7b4f302"

SRC_URI = "file://linht-update.sh"

S = "${WORKDIR}"

do_install() {
    install -d ${D}${sbindir}
    install -m 0755 ${WORKDIR}/linht-update.sh ${D}${sbindir}/linht-update
}

FILES:${PN} = "${sbindir}/linht-update"
RDEPENDS:${PN} = "bash coreutils util-linux rsync tar zstd linht-data-partition"
