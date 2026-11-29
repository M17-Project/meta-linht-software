FILESEXTRAPATHS:prepend := "${THISDIR}/files:"

# gpsd reads the NMEA pass-through of linht-gnssd, see files/gpsd.machine.
SRC_URI += "file://gpsd.machine"

inherit update-alternatives

do_install() {
    install -d ${D}${sysconfdir}/default
    install -m 0644 ${WORKDIR}/gpsd.machine ${D}${sysconfdir}/default/gpsd.machine
}

# The gpsd package links /etc/default/gpsd to gpsd.default at the default
# priority (10). A higher priority makes the link point here.
ALTERNATIVE:${PN} = "gpsd-defaults"
ALTERNATIVE_LINK_NAME[gpsd-defaults] = "${sysconfdir}/default/gpsd"
ALTERNATIVE_TARGET[gpsd-defaults] = "${sysconfdir}/default/gpsd.machine"
ALTERNATIVE_PRIORITY[gpsd-defaults] = "20"

CONFFILES:${PN} += "${sysconfdir}/default/gpsd.machine"
