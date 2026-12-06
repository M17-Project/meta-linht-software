FILESEXTRAPATHS:prepend := "${THISDIR}/files:"

DEPENDS += "gdk-pixbuf-native"

PRINC = "8"

SRC_URI += "file://splash.png"
SRC_URI += "file://psplash-colors.h"
SRC_URI += "file://50-linht-oneshot.conf"
SRC_URI += "file://50-linht-wait-fifo.conf"

SPLASH_IMAGES = "file://splash.png;outsuffix=default"
COLORS = "file://psplash-colors.h"

PACKAGECONFIG:remove = "progress-bar"

# psplash-network.service as oneshot, so that psplash-quit waits for it
# (see the comment in 50-linht-oneshot.conf). psplash-systemd.service
# waits for the FIFO (see 50-linht-wait-fifo.conf).
do_install:append() {
    install -d ${D}${systemd_system_unitdir}/psplash-network.service.d
    install -m 0644 ${WORKDIR}/50-linht-oneshot.conf \
        ${D}${systemd_system_unitdir}/psplash-network.service.d/
    install -d ${D}${systemd_system_unitdir}/psplash-systemd.service.d
    install -m 0644 ${WORKDIR}/50-linht-wait-fifo.conf \
        ${D}${systemd_system_unitdir}/psplash-systemd.service.d/
}
FILES:${PN} += "${systemd_system_unitdir}/psplash-network.service.d"
FILES:${PN} += "${systemd_system_unitdir}/psplash-systemd.service.d"
