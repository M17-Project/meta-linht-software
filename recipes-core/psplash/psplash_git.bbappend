FILESEXTRAPATHS:prepend := "${THISDIR}/files:"

DEPENDS += "gdk-pixbuf-native"

PRINC = "8"

SRC_URI += "file://splash.png"
SRC_URI += "file://psplash-colors.h"
SRC_URI += "file://50-linht-oneshot.conf"
SRC_URI += "file://50-linht-wait-fifo.conf"
SRC_URI += "file://linht-psplash-start.service"

# The callsign under the picture, centered at the bottom, in the font of
# linht-menu, as the U-Boot splash draws it (meta-linht-hardware 0006)
SRC_URI += "file://0001-psplash-LinHT-the-callsign-under-the-picture.patch"

# Switch the display on only when the picture is drawn: before that, a
# black screen replaced the same picture of U-Boot for 60 ms
SRC_URI += "file://0002-psplash-LinHT-show-the-first-picture-in-one-go.patch"

SPLASH_IMAGES = "file://splash.png;outsuffix=default"
COLORS = "file://psplash-colors.h"

PACKAGECONFIG:remove = "progress-bar"

# psplash-network.service as oneshot, so that psplash-quit waits for it
# (see the comment in 50-linht-oneshot.conf). psplash-systemd.service
# waits for the FIFO (see 50-linht-wait-fifo.conf). psplash-start.service
# is ours, it does not wait for udev: under another name in the sources, so
# that it does not depend on the order of the layers.
do_install:append() {
    install -m 0644 ${WORKDIR}/linht-psplash-start.service \
        ${D}${systemd_system_unitdir}/psplash-start.service
    install -d ${D}${systemd_system_unitdir}/psplash-network.service.d
    install -m 0644 ${WORKDIR}/50-linht-oneshot.conf \
        ${D}${systemd_system_unitdir}/psplash-network.service.d/
    install -d ${D}${systemd_system_unitdir}/psplash-systemd.service.d
    install -m 0644 ${WORKDIR}/50-linht-wait-fifo.conf \
        ${D}${systemd_system_unitdir}/psplash-systemd.service.d/
}
FILES:${PN} += "${systemd_system_unitdir}/psplash-network.service.d"
FILES:${PN} += "${systemd_system_unitdir}/psplash-systemd.service.d"
