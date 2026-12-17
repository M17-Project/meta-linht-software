SUMMARY = "FART (Fast Amateur Radio Transport), an IP packet radio network"
HOMEPAGE = "https://github.com/M17-Project/FART"
LICENSE = "GPL-3.0-or-later & GPL-3.0-only & BSD-2-Clause"
LIC_FILES_CHKSUM = "file://LICENSE;md5=1ebbd3e34237af26da5dc08a4e440464"

# The station daemon, fartctl and the RF helper of the LinHT, for the FART
# mode of linht-menu. Not FART's own screen (fart-field-ui), it would share
# the display with the menu.

# A fixed commit: the configuration below is made from the one in FART.
# Now the head of its pull request 2, the profiles 14 and 15 on top of
# v2026.12.13 (nobranch: not on master yet). Set it to a commit of master
# once the pull request is merged.
SRCREV_fart = "25ca7d47832f1fed5e72a8d5bbf9e035dbfa02d1"
PV = "2026.12.13+git"

# The LDPC code table is made from 3GPP TS 38.212 during the build. The
# archive is not part of the package.
SRC_URI = " \
    git://github.com/M17-Project/FART.git;protocol=https;nobranch=1;name=fart \
    git://github.com/M17-Project/liblinht-ctrl.git;protocol=https;branch=main;name=ctrl;destsuffix=liblinht-ctrl \
    https://www.3gpp.org/ftp/Specs/archive/38_series/38.212/38212-f20.zip;name=spec;unpack=0 \
    file://linht-fart.service \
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

DEPENDS = "alsa-lib libgpiod libsx1255 systemd"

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
    -DFART_FIELD_UI=OFF \
    -DFART_FIELD_UI_DESKTOP=OFF \
    -DFART_PLATFORM_RPI_SX1255=OFF \
    -DSX1255_LIB=${STAGING_LIBDIR}/libsx1255.a \
    -DLINHT_CTRL_LIB=${CTRL}/liblinht-ctrl.a \
    -DLINHT_CTRL_INCLUDE=${CTRL}/include \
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
    # bench tools, not needed here
    for f in fart-fe fart-pa-test fart-pa-safe fart-alsa-tat; do
        rm -f ${D}${bindir}/$f
    done
    test -x ${D}${bindir}/fart-linht-ctl || bbfatal "fart-linht-ctl was not built (libsx1255, liblinht-ctrl)"

    # FART's configuration of the LinHT with the folders of linht-fart.service
    install -d ${D}${datadir}/linht-fart
    sed -e 's|/opt/fart/bin/|${bindir}/|g' \
        -e 's|/var/lib/fart-field|/var/lib/linht-fart|g' \
        -e 's|/var/lib/fart|/var/lib/linht-fart|g' \
        -e 's|/etc/fart|/var/lib/linht-fart|g' \
        -e 's|/run/fart|/run/linht-fart|g' \
        ${S}/platform/linht/configs/fartd.ini > ${D}${datadir}/linht-fart/fartd.ini
    chmod 0644 ${D}${datadir}/linht-fart/fartd.ini
    grep -q '^include = -/var/lib/linht-fart/radio.ini' ${D}${datadir}/linht-fart/fartd.ini || \
        bbfatal "fartd.ini has no include of radio.ini any more"

    install -D -m 0644 ${WORKDIR}/linht-fart.service ${D}${systemd_system_unitdir}/linht-fart.service
}

# linht-menu starts it
SYSTEMD_SERVICE:${PN} = "linht-fart.service"
SYSTEMD_AUTO_ENABLE = "disable"

FILES:${PN} += "${datadir}/linht-fart"
