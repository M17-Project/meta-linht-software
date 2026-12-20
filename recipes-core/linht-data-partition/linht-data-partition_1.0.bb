SUMMARY = "Second system partition and data partition of the LinHT"
DESCRIPTION = "The image ends with a system partition of a fixed size, slot A \
(wic/linht-mcm-imx93.wks.in in meta-linht-hardware). On the unit this adds \
slot B of the same size for linht-update, and behind it a partition to the \
end of the eMMC, formats that once and mounts it on /home. Partitions that \
are already there are kept, also after the image was flashed again, and \
linht-update does not touch /home."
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
