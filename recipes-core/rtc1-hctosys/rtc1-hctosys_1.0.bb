SUMMARY = "Set the system clock from the battery-backed RTC of LinHT at boot"
DESCRIPTION = "The kernel sets the system clock from rtc0, the BBNSM of the \
i.MX93, which has no backup supply. This oneshot unit reads rtc1, the AB1805 \
on the SoM, with hwclock early in boot. linht-gnssd orders itself after it \
and keeps rtc1 right from GNSS."
LICENSE = "GPL-3.0-only"
LIC_FILES_CHKSUM = "file://${COMMON_LICENSE_DIR}/GPL-3.0-only;md5=c79ff39f19dfec6d293b95dea7b07891"

SRC_URI = "file://rtc1-hctosys.service"

S = "${WORKDIR}"

inherit systemd allarch

SYSTEMD_SERVICE:${PN} = "rtc1-hctosys.service"

do_install() {
    install -d ${D}${systemd_system_unitdir}
    install -m 0644 ${WORKDIR}/rtc1-hctosys.service ${D}${systemd_system_unitdir}/
    sed -i 's|@BASE_SBINDIR@|${base_sbindir}|' ${D}${systemd_system_unitdir}/rtc1-hctosys.service
}

# --rtc and --noadjfile are util-linux options, busybox hwclock has neither.
# util-linux wins the hwclock alternative over busybox (priority 80 vs 50).
RDEPENDS:${PN} = "util-linux-hwclock"
