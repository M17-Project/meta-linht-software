SUMMARY = "TETRA library focused on 32-bit MCUs"
DESCRIPTION = "libtetra receives TETRA DMO and TMO (downlink and uplink): \
synchronisation, MAC, call control, short data, location reports and speech \
channel decoding to 137-bit frames for an ACELP decoder such as OpenACELP, \
and TEA1/TEA2/TEA3 decryption of TMO signalling and speech with keys the \
application provides. The static library comes with the tools tetra_demod, \
tetra_rx, tetra_gen and tetra_tmo_gen."
HOMEPAGE = "https://github.com/sp5wwp/libtetra"
# The TEA, TB5 and TA61 sources are vendored from osmo-tetra and keep their
# AGPL-3.0-or-later license, the rest of libtetra is GPL-3.0-or-later.
LICENSE = "GPL-3.0-or-later & AGPL-3.0-or-later"
LIC_FILES_CHKSUM = "file://LICENSE;md5=1ebbd3e34237af26da5dc08a4e440464 \
                    file://LICENSE-AGPL-3.0;md5=73f1eb20517c55bf9493b7dd6e480788"

SRC_URI = "git://github.com/sp5wwp/libtetra.git;protocol=https;branch=main"
SRCREV = "${AUTOREV}"
# The git revision is appended to the package version automatically.
PV = "0.1.0+git"

S = "${WORKDIR}/git"

inherit cmake

# The tools are off by default when cross compiling, but they are useful on
# the unit: tetra_rx -s writes speech frames for oa_decode of OpenACELP.
# The tests need Catch2 and cannot run on the build host.
# Crypto (off upstream by default) adds TEA1/2/3 keystreams, TB5, TA61
# identity decryption and the key provider interface of the TMO receiver
# (tetra_tmo_set_key_provider, tetra_tmo_set_cck_provider). It is fixed in
# the generated tetra_config.h for every program built against this copy.
# The tools do not use it, it is for applications. ETSI EN 300 392-7 makes
# the TETRA algorithms available on a restricted basis, see the README of
# libtetra for the ETSI TS 101 053 terms.
# PIC, so that the static library can also go into shared objects built on
# the unit, such as a GNU Radio block.
EXTRA_OECMAKE += " \
    -DTETRA_BUILD_TOOLS=ON \
    -DTETRA_BUILD_TESTS=OFF \
    -DTETRA_ENABLE_CRYPTO=ON \
    -DCMAKE_POSITION_INDEPENDENT_CODE=ON \
"

# The CMake install rules cover the library, the headers and the CMake
# package (find_package(libtetra CONFIG)), not the tools.
do_install:append() {
    install -d ${D}${bindir}
    for tool in tetra_demod tetra_rx tetra_gen tetra_tmo_gen; do
        install -m 0755 ${B}/$tool ${D}${bindir}/
    done
}
