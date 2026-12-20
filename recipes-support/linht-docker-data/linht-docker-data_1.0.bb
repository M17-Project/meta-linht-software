SUMMARY = "Docker and containerd data on the data partition of the LinHT"
DESCRIPTION = "Images, containers and volumes are kept in /home/.docker and \
/home/.containerd instead of /var/lib. They have the space of the data \
partition there, are the same for both system slots, and stay when \
linht-update writes a new system or the image is flashed again."
LICENSE = "MIT"
LIC_FILES_CHKSUM = "file://${COMMON_LICENSE_DIR}/MIT;md5=0835ade698e0bcf8506ecda2f7b4f302"

SRC_URI = " \
    file://daemon.json \
    file://config.toml \
    file://home.conf \
"

S = "${WORKDIR}"

do_install() {
    install -d ${D}${sysconfdir}/docker ${D}${sysconfdir}/containerd
    install -m 0644 ${WORKDIR}/daemon.json ${D}${sysconfdir}/docker/
    install -m 0644 ${WORKDIR}/config.toml ${D}${sysconfdir}/containerd/
    for unit in docker.service containerd.service; do
        install -d ${D}${systemd_system_unitdir}/$unit.d
        install -m 0644 ${WORKDIR}/home.conf ${D}${systemd_system_unitdir}/$unit.d/linht-home.conf
    done
}

FILES:${PN} = " \
    ${sysconfdir}/docker/daemon.json \
    ${sysconfdir}/containerd/config.toml \
    ${systemd_system_unitdir}/docker.service.d/linht-home.conf \
    ${systemd_system_unitdir}/containerd.service.d/linht-home.conf \
"
RDEPENDS:${PN} = "linht-data-partition"
