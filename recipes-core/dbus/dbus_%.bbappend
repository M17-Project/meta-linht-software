FILESEXTRAPATHS:prepend := "${THISDIR}/files:"

# D-Bus before sysinit.target, for the battery and the GNSS state in the
# header of linht-menu (see the comments in the files)
SRC_URI:append:class-target = " file://50-linht-early-socket.conf file://50-linht-early-service.conf"

do_install:append:class-target() {
    install -D -m 0644 ${WORKDIR}/50-linht-early-socket.conf \
        ${D}${systemd_system_unitdir}/dbus.socket.d/50-linht-early.conf
    install -D -m 0644 ${WORKDIR}/50-linht-early-service.conf \
        ${D}${systemd_system_unitdir}/dbus.service.d/50-linht-early.conf
}

FILES:${PN} += "${systemd_system_unitdir}/dbus.socket.d ${systemd_system_unitdir}/dbus.service.d"
