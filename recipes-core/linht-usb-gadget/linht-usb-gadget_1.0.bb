SUMMARY = "USB network of the LinHT: a configfs NCM gadget with stable MAC addresses"
DESCRIPTION = "Sets up usb0 as a single-configuration NCM gadget before \
systemd-networkd starts. The MAC addresses come from the i.MX93 chip serial, \
so they are stable on a unit and differ between units. Replaces the kernel's \
g_ether (CONFIG_USB_ETH, switched off in meta-linht-hardware)."
LICENSE = "MIT"
LIC_FILES_CHKSUM = "file://${COMMON_LICENSE_DIR}/MIT;md5=0835ade698e0bcf8506ecda2f7b4f302"

SRC_URI = " \
    file://linht-usb-gadget.sh \
    file://linht-usb-gadget.service \
"

S = "${WORKDIR}"

inherit systemd

SYSTEMD_SERVICE:${PN} = "linht-usb-gadget.service"

do_install() {
    install -d ${D}${sbindir} ${D}${systemd_system_unitdir}
    install -m 0755 ${WORKDIR}/linht-usb-gadget.sh ${D}${sbindir}/linht-usb-gadget
    install -m 0644 ${WORKDIR}/linht-usb-gadget.service ${D}${systemd_system_unitdir}/
}

FILES:${PN} = "${sbindir}/linht-usb-gadget ${systemd_system_unitdir}/linht-usb-gadget.service"
RDEPENDS:${PN} = "coreutils"
