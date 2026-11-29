SUMMARY = "Simple and easy-to-use library to enjoy videogames programming"
HOMEPAGE = "https://www.raylib.com"
LICENSE = "Zlib"
LIC_FILES_CHKSUM = "file://LICENSE;md5=e5c04526673eda16f837e05cb1177261"

DEPENDS = "libdrm mesa linux-libc-headers"

# Use git with AUTOREV to avoid checksum issues
SRCREV_raylib = "5.5"
SRCREV_raygui = "4.0"

SRC_URI = "git://github.com/raysan5/raylib.git;protocol=https;branch=master;name=raylib;destsuffix=raylib \
           git://github.com/raysan5/raygui.git;protocol=https;branch=master;name=raygui;destsuffix=raygui"

S = "${WORKDIR}/raylib"

inherit pkgconfig

# Disable network check warnings for AUTOREV
SRCREV_FORMAT = "raylib_raygui"

do_compile() {
    cd ${S}/src
    
    # Fix the hardcoded include path in Makefile
    sed -i 's|-I/usr/include/libdrm|-I${STAGING_INCDIR}/libdrm -I${STAGING_INCDIR}/drm|g' Makefile
    
    # CUSTOM_LDFLAGS, not LDFLAGS: a LDFLAGS on the command line overrides
    # the Makefile's own LDFLAGS, which carry -soname libraylib.so.550.
    # Without a SONAME, programs linked against raylib record a NEEDED
    # entry for the unversioned libraylib.so, which only raylib-dev ships.
    oe_runmake PLATFORM=PLATFORM_DRM RAYLIB_LIBTYPE=SHARED \
               CC="${CC}" \
               AR="${AR}" \
               RANLIB="${RANLIB}" \
               CUSTOM_LDFLAGS="${LDFLAGS} -L${STAGING_LIBDIR}"
}

do_install() {
    install -d ${D}${libdir}
    install -d ${D}${includedir}
    
    # Install raylib library
    install -m 0644 ${S}/src/libraylib.so.5.5.0 ${D}${libdir}/
    ln -sf libraylib.so.5.5.0 ${D}${libdir}/libraylib.so.550
    ln -sf libraylib.so.550 ${D}${libdir}/libraylib.so
    
    # Install raylib headers
    install -m 0644 ${S}/src/raylib.h ${D}${includedir}/
    install -m 0644 ${S}/src/raymath.h ${D}${includedir}/
    install -m 0644 ${S}/src/rlgl.h ${D}${includedir}/
    install -m 0644 ${S}/src/rcamera.h ${D}${includedir}/
    
    # Install raygui header from separate git repo
    install -m 0644 ${WORKDIR}/raygui/src/raygui.h ${D}${includedir}/
}

# Create separate packages for raygui
PACKAGES += "${PN}-raygui"

FILES:${PN} += "${libdir}/libraylib.so.*"
FILES:${PN}-dev += " \
    ${includedir}/raylib.h \
    ${includedir}/raymath.h \
    ${includedir}/rlgl.h \
    ${includedir}/rcamera.h \
    ${libdir}/libraylib.so \
"
FILES:${PN}-raygui = "${includedir}/raygui.h"

RDEPENDS:${PN}-raygui = "${PN}"
