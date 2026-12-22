SUMMARY = "Updates the system of a running LinHT from a root file system archive"
DESCRIPTION = "linht-update takes a package of linht-build, the wic image in \
it or the rootfs.tar.zst of an image build and writes the new system into \
the system partition that is not running (slot A or B), tells U-Boot to \
start that one (linht-boot-script in meta-linht-hardware) and reboots. The \
running system and /home (linht-data-partition) are not touched. linht-web \
starts it from its Update page."
LICENSE = "MIT"
LIC_FILES_CHKSUM = "file://${COMMON_LICENSE_DIR}/MIT;md5=0835ade698e0bcf8506ecda2f7b4f302"

SRC_URI = " \
    file://linht-update.sh \
    file://linht-boot-ok.service \
    file://linht-boot-watch.service \
"

S = "${WORKDIR}"

# The way back after a new system did not start (boot.scr of
# linht-boot-script counts the starts): the end of the trial when the system
# is up, and a restart when it is not up after 5 minutes
inherit systemd
SYSTEMD_SERVICE:${PN} = "linht-boot-ok.service linht-boot-watch.service"

do_install() {
    install -d ${D}${sbindir}
    install -m 0755 ${WORKDIR}/linht-update.sh ${D}${sbindir}/linht-update
    install -d ${D}${systemd_system_unitdir}
    install -m 0644 ${WORKDIR}/linht-boot-ok.service ${WORKDIR}/linht-boot-watch.service ${D}${systemd_system_unitdir}/
}

FILES:${PN} = " \
    ${sbindir}/linht-update \
    ${systemd_system_unitdir}/linht-boot-ok.service \
    ${systemd_system_unitdir}/linht-boot-watch.service \
"
RDEPENDS:${PN} = "bash coreutils util-linux util-linux-blkdiscard rsync tar zstd e2fsprogs-mke2fs e2fsprogs-e2fsck e2fsprogs-resize2fs libubootenv-bin linht-data-partition"
