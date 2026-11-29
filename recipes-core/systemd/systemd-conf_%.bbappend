FILESEXTRAPATHS:prepend := "${THISDIR}/files:"

SRC_URI += "file://20-usb0.network"
SRC_URI += "file://50-linht-powerkey.conf"
SRC_URI += "file://10-linht-no-timesyncd.preset"
SRC_URI += "file://10-linht-watchdog.conf"
SRC_URI += "file://50-linht-journal.conf"
SRC_URI += "file://var-volatile-log-journal.mount"

do_install:append() {
    install -d ${D}${sysconfdir}/systemd/network
    install -m 0644 ${WORKDIR}/20-usb0.network ${D}${sysconfdir}/systemd/network/

    install -d ${D}${sysconfdir}/systemd/logind.conf.d
    install -m 0644 ${WORKDIR}/50-linht-powerkey.conf ${D}${sysconfdir}/systemd/logind.conf.d/

    # No NTP on LinHT. The preset keeps systemd-timesyncd out of
    # sysinit.target.wants when the image runs "systemctl preset-all" ...
    install -d ${D}${systemd_unitdir}/system-preset
    install -m 0644 ${WORKDIR}/10-linht-no-timesyncd.preset ${D}${systemd_unitdir}/system-preset/

    # ... and masking the unit stops D-Bus activation of
    # org.freedesktop.timesync1 and "timedatectl set-ntp true" from starting it
    # behind our back. Undo on a running target with:
    #     systemctl unmask systemd-timesyncd.service
    install -d ${D}${sysconfdir}/systemd/system
    ln -sf /dev/null ${D}${sysconfdir}/systemd/system/systemd-timesyncd.service

    # Hardware watchdog fed by PID 1, see the comment in the file.
    install -d ${D}${systemd_unitdir}/system.conf.d
    install -m 0644 ${WORKDIR}/10-linht-watchdog.conf ${D}${systemd_unitdir}/system.conf.d/

    # Persistent journal, limited to 100 MB, see the comments in both files.
    # The mount unit is enabled here: systemd-conf has no SYSTEMD_SERVICE.
    install -d ${D}${systemd_unitdir}/journald.conf.d
    install -m 0644 ${WORKDIR}/50-linht-journal.conf ${D}${systemd_unitdir}/journald.conf.d/
    install -d ${D}${systemd_system_unitdir}/local-fs.target.wants
    install -m 0644 ${WORKDIR}/var-volatile-log-journal.mount ${D}${systemd_system_unitdir}/
    ln -sf ../var-volatile-log-journal.mount \
        ${D}${systemd_system_unitdir}/local-fs.target.wants/var-volatile-log-journal.mount
    install -d ${D}${localstatedir}/lib/journal-persistent
}

# Add this line to package the new file
FILES:${PN} += "${sysconfdir}/systemd/network/20-usb0.network"
FILES:${PN} += "${sysconfdir}/systemd/logind.conf.d/50-linht-powerkey.conf"
FILES:${PN} += "${systemd_unitdir}/system-preset/10-linht-no-timesyncd.preset"
FILES:${PN} += "${sysconfdir}/systemd/system/systemd-timesyncd.service"
FILES:${PN} += "${systemd_unitdir}/system.conf.d/10-linht-watchdog.conf"
FILES:${PN} += "${systemd_unitdir}/journald.conf.d/50-linht-journal.conf"
FILES:${PN} += "${systemd_system_unitdir}/var-volatile-log-journal.mount"
FILES:${PN} += "${systemd_system_unitdir}/local-fs.target.wants/var-volatile-log-journal.mount"
FILES:${PN} += "${localstatedir}/lib/journal-persistent"
