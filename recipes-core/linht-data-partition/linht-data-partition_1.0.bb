SUMMARY = "Data partition of the LinHT, mounted on /home"
DESCRIPTION = "The image ends with a root partition of a fixed size \
(wic/linht-mcm-imx93.wks.in in meta-linht-hardware). On the unit this adds a \
partition from there to the end of the eMMC, formats it once and mounts it \
on /home. A partition that is already there is kept, also after the image \
was flashed again, and linht-update does not touch it."
LICENSE = "MIT"
LIC_FILES_CHKSUM = "file://${COMMON_LICENSE_DIR}/MIT;md5=0835ade698e0bcf8506ecda2f7b4f302"

SRC_URI = " \
    file://linht-data-partition.sh \
    file://linht-data-partition.service \
    file://home.mount \
"

S = "${WORKDIR}"

inherit systemd

# home.mount pulls the service in
SYSTEMD_SERVICE:${PN} = "home.mount"

do_install() {
    install -d ${D}${sbindir} ${D}${systemd_system_unitdir}
    install -m 0755 ${WORKDIR}/linht-data-partition.sh ${D}${sbindir}/linht-data-partition
    install -m 0644 ${WORKDIR}/linht-data-partition.service ${D}${systemd_system_unitdir}/
    install -m 0644 ${WORKDIR}/home.mount ${D}${systemd_system_unitdir}/
}

FILES:${PN} = " \
    ${sbindir}/linht-data-partition \
    ${systemd_system_unitdir}/linht-data-partition.service \
    ${systemd_system_unitdir}/home.mount \
"
RDEPENDS:${PN} = "bash coreutils util-linux e2fsprogs-mke2fs"
