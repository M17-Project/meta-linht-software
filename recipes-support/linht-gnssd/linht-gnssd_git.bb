SUMMARY = "LG77L GNSS daemon for the LinHT handheld transceiver"
DESCRIPTION = "linht-gnssd owns the Quectel LG77L receiver on /dev/ttyLP2. It \
offers position, time and satellites on the system D-Bus \
(org.m17project.linht.Gnss1), watches the NMEA stream, passes it on through a \
pty and a unix socket, and sets the system clock and the AB1805 RTC from GNSS."
HOMEPAGE = "https://github.com/M17-Project/LinHT-utils"
LICENSE = "GPL-3.0-or-later"
LIC_FILES_CHKSUM = "file://../LICENSE;md5=1ebbd3e34237af26da5dc08a4e440464"

# Same repository as linht-utils, only the gnssd/ directory is built.
SRC_URI = "git://github.com/M17-Project/LinHT-utils.git;protocol=https;branch=main"
SRCREV = "${AUTOREV}"
# The git revision is appended to the package version automatically.
PV = "0.1+git"

S = "${WORKDIR}/git/gnssd"

inherit systemd

# sd-bus from libsystemd, nothing else.
DEPENDS = "systemd"

SYSTEMD_SERVICE:${PN} = "linht-gnssd.service"
# Enabled at boot, so the clock and the AB1805 RTC follow GNSS in every mode.
# The FART field logger reads GNSS over D-Bus (FART v2026.11.24 and later).
SYSTEMD_AUTO_ENABLE = "enable"

EXTRA_OEMAKE = "CC='${CC}' CFLAGS='${CFLAGS}' LDFLAGS='${LDFLAGS}'"

do_compile() {
    oe_runmake linht-gnssd
}

do_install() {
    oe_runmake install DESTDIR=${D} PREFIX=${prefix} SYSCONFDIR=${sysconfdir} \
        UNITDIR=${systemd_system_unitdir} DBUSDIR=${datadir}/dbus-1/system.d
}

FILES:${PN} += "${systemd_system_unitdir}/linht-gnssd.service \
                ${datadir}/dbus-1/system.d/org.m17project.linht.Gnss1.conf \
                ${sysconfdir}/linht/gnssd.conf"

CONFFILES:${PN} += "${sysconfdir}/linht/gnssd.conf"
