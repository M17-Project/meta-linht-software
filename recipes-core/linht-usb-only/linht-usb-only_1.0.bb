SUMMARY = "LinHT: no password over the USB cable only"
DESCRIPTION = "linht-web and sshd let the owner's computer on the USB cable \
in without a password. Over all other networks (FART, a Wi-Fi) linht-web \
asks for its password and sshd takes only keys (50-linht.conf). \
linht-usb-only makes sure that the USB address is reached only over usb0: \
an iptables chain drops what comes for 10.17.17.0/24 on other interfaces."
LICENSE = "MIT"
LIC_FILES_CHKSUM = "file://${COMMON_LICENSE_DIR}/MIT;md5=0835ade698e0bcf8506ecda2f7b4f302"

SRC_URI = " \
    file://linht-usb-only.sh \
    file://linht-usb-only.service \
    file://50-linht.conf \
"

S = "${WORKDIR}"

inherit systemd

SYSTEMD_SERVICE:${PN} = "linht-usb-only.service"

do_install() {
    install -d ${D}${sbindir} ${D}${systemd_system_unitdir} ${D}${sysconfdir}/ssh/sshd_config.d
    install -m 0755 ${WORKDIR}/linht-usb-only.sh ${D}${sbindir}/linht-usb-only
    install -m 0644 ${WORKDIR}/linht-usb-only.service ${D}${systemd_system_unitdir}/
    install -m 0644 ${WORKDIR}/50-linht.conf ${D}${sysconfdir}/ssh/sshd_config.d/
}

FILES:${PN} = " \
    ${sbindir}/linht-usb-only \
    ${systemd_system_unitdir}/linht-usb-only.service \
    ${sysconfdir}/ssh/sshd_config.d/50-linht.conf \
"
RDEPENDS:${PN} = "iptables"
