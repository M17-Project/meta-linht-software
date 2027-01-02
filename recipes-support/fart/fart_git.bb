SUMMARY = "FART (Fast Amateur Radio Transport), an IP packet radio network"
HOMEPAGE = "https://github.com/M17-Project/FART"
LICENSE = "GPL-3.0-or-later & GPL-3.0-only & BSD-2-Clause"
LIC_FILES_CHKSUM = "file://LICENSE;md5=1ebbd3e34237af26da5dc08a4e440464"

# The station daemon, fartctl, the RF helper of the LinHT and the field UI,
# FART's own screen. linht-menu hands the display over to it.
#
# The tools the field UI starts come unchanged from FART: the link mode
# (fart-link), the roles (fart-mode role-apply), the field test, the PA test,
# the field logger and fart-web, with their units. They expect the layout of
# FART's installer, which links give them: /opt/fart/bin (the programs of
# /usr/bin and the scripts), /etc/fart (-> /var/lib/linht-fart, kept across
# updates), /run/fart (the runtime folder of linht-fart.service) and
# fartd.service (an alias of linht-fart.service). None of the units is
# enabled: the UI starts what it needs.

# A fixed commit of master: the configuration below is made from the one in
# FART. v2026.12.13 plus the profiles 14 and 15, the decoder thread, fewer
# M33 wake-ups, the faster transmitter and the ACK filter ([mac] ack_filter,
# the menu turns it on).
SRCREV_fart = "140c342792c38eef0a6d9a5ea5703afcc8dff8c5"
PV = "2026.12.13+git"

# The LDPC code table is made from 3GPP TS 38.212 during the build. The
# archive is not part of the package.
SRC_URI = " \
    git://github.com/M17-Project/FART.git;protocol=https;branch=master;name=fart \
    git://github.com/M17-Project/liblinht-ctrl.git;protocol=https;branch=main;name=ctrl;destsuffix=liblinht-ctrl \
    https://www.3gpp.org/ftp/Specs/archive/38_series/38.212/38212-f20.zip;name=spec;unpack=0 \
    file://linht-fart.service \
    file://linht-fart-ui.service \
    file://linht-fart-ui \
    file://sound.conf \
    file://0001-field-ui-exit-command-and-light-at-the-start.patch \
"
SRC_URI[spec.sha256sum] = "74f51f41d940f0a3bdca28ee5d55ab44de13bb367a759590e2b9147e681f047b"

# FART keys the transmitter within a millisecond, so its helper keeps the
# GPIO lines requested. That patch of FART is not for the shared
# liblinht-ctrl: linht-tx-off could not switch off the PA of a program that
# hangs. The helper gets a patched copy of its own, linked statically.
SRCREV_ctrl = "a3cd426cb7a22b9e0d525cf7799eb1252657ba88"
SRCREV_FORMAT = "fart_ctrl"

S = "${WORKDIR}/git"
CTRL = "${WORKDIR}/liblinht-ctrl"

DEPENDS = "alsa-lib libgpiod libsx1255 raylib systemd"

inherit cmake pkgconfig python3native systemd

# The ALSA values are those of platform/linht/linht.cmake
# libsx1255 is linked statically, as liblinht-ctrl: libsx1255.so has no
# SONAME, the package check does not find the package it comes from
EXTRA_OECMAKE = " \
    -DBUILD_TESTING=OFF \
    -DFART_VERSION=${PV} \
    -DFART_WITH_ALSA=ON \
    -DFART_ALSA_PERIOD_US=512 \
    -DFART_ALSA_RX_BUFFER_US=4000 \
    -DFART_SPEC_DIR=${WORKDIR} \
    -DFART_FIELD_UI=ON \
    -DFART_FIELD_UI_DESKTOP=OFF \
    -DFART_PLATFORM_RPI_SX1255=OFF \
    -DSX1255_LIB=${STAGING_LIBDIR}/libsx1255.a \
    -DLINHT_CTRL_LIB=${CTRL}/liblinht-ctrl.a \
    -DLINHT_CTRL_INCLUDE=${CTRL}/include \
    -DFU_LINHT_CTRL_LIB=${CTRL}/liblinht-ctrl.a \
    -DFU_LINHT_CTRL_INCLUDE=${CTRL}/include \
"

do_configure:prepend() {
    cd ${CTRL}
    if ! grep -q linht_ctrl_gpio_release_all include/liblinht-ctrl.h; then
        patch -p1 < ${S}/platform/linht/package/patches/liblinht-ctrl-fast-turnaround.patch
    fi
    rm -f liblinht-ctrl.a
    for f in gpio pwm backlight attenuator; do
        ${CC} ${CFLAGS} -Iinclude -c src/$f.c -o $f.o
        ${AR} rcs liblinht-ctrl.a $f.o
    done
    cd -
}

do_install:append() {
    # bench tools, not needed here (the PA test of the UI needs fart-pa-test
    # and fart-pa-safe)
    for f in fart-fe fart-alsa-tat; do
        rm -f ${D}${bindir}/$f
    done
    test -x ${D}${bindir}/fart-linht-ctl || bbfatal "fart-linht-ctl was not built (libsx1255, liblinht-ctrl)"

    test -x ${D}${bindir}/fart-field-ui || bbfatal "fart-field-ui was not built (raylib)"
    # the recorder for the manual and the test of the link states
    rm -f ${D}${bindir}/fart-field-ui-rec ${D}${bindir}/fart-field-linkq
    # FART's own installer packs it, cmake does not install it
    install -m 0755 ${B}/tools/keygen/fart-keygen ${D}${bindir}/
    install -m 0755 ${WORKDIR}/linht-fart-ui ${D}${bindir}/

    # FART's configuration of the LinHT with the folders of linht-fart.service.
    # Without its comments: the field UI reads the first 16 KB of the file and
    # writes them back when the callsign changes, with them it has 21 KB.
    install -d ${D}${datadir}/linht-fart
    sed -e 's|/opt/fart/bin/|${bindir}/|g' \
        -e 's|/var/lib/fart-field|/var/lib/linht-fart|g' \
        -e 's|/var/lib/fart|/var/lib/linht-fart|g' \
        -e 's|/etc/fart|/var/lib/linht-fart|g' \
        -e 's|^include = -/var/lib/linht-fart/radio.ini|include = -/var/lib/linht-fart/linht.ini\n&|' \
        -e '/^[[:space:]]*#/d' -e 's|[[:space:]][[:space:]]*#.*||' -e '/^[[:space:]]*$/d' \
        ${S}/platform/linht/configs/fartd.ini > ${D}${datadir}/linht-fart/fartd.ini
    chmod 0644 ${D}${datadir}/linht-fart/fartd.ini
    grep -q '^include = -/var/lib/linht-fart/radio.ini' ${D}${datadir}/linht-fart/fartd.ini || \
        bbfatal "fartd.ini has no include of radio.ini any more"

    echo "version=${PV}" > ${D}${datadir}/linht-fart/VERSION
    install -m 0644 ${WORKDIR}/sound.conf ${D}${datadir}/linht-fart/
    install -D -m 0644 ${WORKDIR}/linht-fart.service ${D}${systemd_system_unitdir}/linht-fart.service
    install -m 0644 ${WORKDIR}/linht-fart-ui.service ${D}${systemd_system_unitdir}/

    # FART's own tools and units in the layout of its installer
    install -d ${D}/opt/fart/bin ${D}/opt/fart/share/field-test ${D}/opt/fart/share/web
    for f in fartd fartctl fart-keygen fart-iq-decode fart-uplink fart-linht-ctl fart-field-ui \
             fart-pa-test fart-pa-safe; do
        test -x ${D}${bindir}/$f || bbfatal "$f was not built"
        ln -s ${bindir}/$f ${D}/opt/fart/bin/$f
    done
    install -m 0755 ${S}/platform/linht/link/fart-link.py ${D}/opt/fart/bin/fart-link
    install -m 0755 ${S}/platform/linht/scripts/fart-mode ${D}/opt/fart/bin/fart-mode
    install -m 0755 ${S}/platform/linht/field-test/field-test.py ${D}/opt/fart/bin/fart-field-test
    for f in ${S}/platform/linht/field-log/*.py; do
        install -m 0755 $f ${D}/opt/fart/bin/
    done
    install -m 0755 ${S}/tools/web/fart-web.py ${D}/opt/fart/bin/fart-web
    cp -r --no-preserve=ownership ${S}/tools/web/static/. ${D}/opt/fart/share/web/
    install -m 0644 ${S}/docs/style/fonts/linht/LinHTField6x12.ttf \
        ${S}/docs/style/fonts/linht/font6x12-OFL.txt ${D}/opt/fart/share/web/
    echo "${SRCREV_fart}" > ${D}/opt/fart/share/field-test/gitrev
    ln -s ${datadir}/linht-fart/VERSION ${D}/opt/fart/VERSION
    install -d ${D}${sysconfdir}
    ln -s ${localstatedir}/lib/linht-fart ${D}${sysconfdir}/fart
    # the templates: linht-fart-ui copies a missing one to /var/lib/linht-fart
    for f in link.conf field-test.conf pa-test.conf role-client.ini role-hotspot.ini; do
        install -m 0644 ${S}/platform/linht/configs/$f ${D}${datadir}/linht-fart/
    done
    for u in fart-link-net.service fart-link-quiet.service fart-link.target \
             fart-field-test@.service fart-pa-test@.service fart-field-log.service fart-web.service; do
        install -m 0644 ${S}/platform/linht/systemd/$u ${D}${systemd_system_unitdir}/
    done
    ln -s linht-fart.service ${D}${systemd_system_unitdir}/fartd.service
}

# linht-menu starts it
SYSTEMD_SERVICE:${PN} = "linht-fart.service linht-fart-ui.service"
SYSTEMD_AUTO_ENABLE = "disable"

# FART's units are not in SYSTEMD_SERVICE (not enabled), so not in FILES by
# systemd.bbclass either
FILES:${PN} += "${datadir}/linht-fart ${datadir}/field-ui /opt/fart ${sysconfdir}/fart \
                ${systemd_system_unitdir}"

# fart-link and the field test: Python, NAT and the firewall
RDEPENDS:${PN} += "python3 iptables"
