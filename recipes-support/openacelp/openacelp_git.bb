SUMMARY = "Free fixed-point ACELP speech codec, TETRA compatible"
DESCRIPTION = "OpenACELP is a fixed-point ACELP encoder and decoder that \
interoperates with the TETRA full-rate codec (ETSI EN 300 395-2, 137 bits \
per 30 ms frame). The decoder output matches the ETSI reference decoder. The \
static library comes with the tools oa_encode and oa_decode."
HOMEPAGE = "https://github.com/sp5wwp/OpenACELP"
LICENSE = "GPL-3.0-or-later"
LIC_FILES_CHKSUM = "file://LICENSE;md5=1ebbd3e34237af26da5dc08a4e440464"

SRC_URI = "git://github.com/sp5wwp/OpenACELP.git;protocol=https;branch=master"
SRCREV = "${AUTOREV}"
# No version upstream. The git revision is appended automatically.
PV = "0.0+git"

S = "${WORKDIR}/git"

# Upstream's default CFLAGS are -std=gnu17 -O2 -Wall -Wextra, keep the
# standard and the warnings next to the OE flags. PIC, so that the static
# library can also go into shared objects built on the unit.
OA_CFLAGS = "${CFLAGS} -std=gnu17 -Wall -Wextra -fPIC"
EXTRA_OEMAKE = "CC='${CC}' AR='${AR}' CFLAGS='${OA_CFLAGS}'"

do_compile() {
    oe_runmake build/libopenacelp.a

    # The Makefile links the apps without LDFLAGS, link them here.
    for app in oa_encode oa_decode; do
        ${CC} ${OA_CFLAGS} ${LDFLAGS} -Iinclude -Isrc \
            -o build/$app apps/$app.c build/libopenacelp.a
    done
}

# The Makefile has no install target.
do_install() {
    install -Dm 0644 ${S}/include/openacelp.h ${D}${includedir}/openacelp.h
    install -Dm 0644 ${S}/build/libopenacelp.a ${D}${libdir}/libopenacelp.a
    install -d ${D}${bindir}
    install -m 0755 ${S}/build/oa_encode ${S}/build/oa_decode ${D}${bindir}/
}
