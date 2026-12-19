SUMMARY = "BQ25792 charger daemon for the LinHT handheld transceiver"
DESCRIPTION = "linht-chargerd owns the TI BQ25792 charger on I2C bus 2. It \
kicks the charger watchdog, sets the charge voltage, offers the readings and \
battery estimates on the system D-Bus (org.m17project.linht.Charger1) and \
gives quiet leases, which put the charger in HIZ while the radio receives."
HOMEPAGE = "https://github.com/M17-Project/LinHT-utils"
LICENSE = "GPL-3.0-or-later"
LIC_FILES_CHKSUM = "file://../LICENSE;md5=1ebbd3e34237af26da5dc08a4e440464"

# Same repository as linht-utils, only the chargerd/ directory is built.
SRC_URI = "git://github.com/M17-Project/LinHT-utils.git;protocol=https;branch=main"
SRCREV = "${AUTOREV}"
# The git revision is appended to the package version automatically.
PV = "0.1+git"

S = "${WORKDIR}/git/chargerd"

inherit systemd

# sd-bus from libsystemd, nothing else.
DEPENDS = "systemd"

SYSTEMD_SERVICE:${PN} = "linht-chargerd.service"
SYSTEMD_AUTO_ENABLE = "enable"

EXTRA_OEMAKE = "CC='${CC}' CFLAGS='${CFLAGS}' LDFLAGS='${LDFLAGS}'"

do_compile() {
    oe_runmake linht-chargerd
}

do_install() {
    oe_runmake install DESTDIR=${D} PREFIX=${prefix} SYSCONFDIR=${sysconfdir} \
        UNITDIR=${systemd_system_unitdir} DBUSDIR=${datadir}/dbus-1/system.d
}

FILES:${PN} += "${systemd_system_unitdir}/linht-chargerd.service \
                ${datadir}/dbus-1/system.d/org.m17project.linht.Charger1.conf \
                ${sysconfdir}/linht/chargerd.conf"

# Rev B units set "pfm = on" locally, keep that over package updates.
CONFFILES:${PN} += "${sysconfdir}/linht/chargerd.conf"
