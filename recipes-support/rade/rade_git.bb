SUMMARY = "RADE, the radio autoencoder of FreeDV, in C (speech modem, V1 and V2)"
HOMEPAGE = "https://github.com/freedv/rade_c"
LICENSE = "BSD-2-Clause & BSD-3-Clause"
LIC_FILES_CHKSUM = "file://LICENSE;md5=a5372dba71930d11dd325985a4571db5 \
                    file://${WORKDIR}/opus-${OPUS_VERSION}/COPYING;md5=4b365c2155d66e550e1447075d6744a5"

# librade contains the neural speech parts of Opus and takes its release
# tarball, nothing is downloaded during the build
OPUS_VERSION = "1.6.1"
SRC_URI = "git://github.com/freedv/rade_c.git;protocol=https;branch=main \
           https://downloads.xiph.org/releases/opus/opus-${OPUS_VERSION}.tar.gz;name=opus"
SRCREV = "9d7a950dd6139d3a054a57a98aa19fae52471f6c"
SRC_URI[opus.sha256sum] = "6ffcb593207be92584df15b32466ed64bbec99109f007c82205f0194572411a1"

PV = "2.5+git${SRCPV}"
S = "${WORKDIR}/git"

inherit cmake pkgconfig

# the build of Opus inside is started with $(MAKE)
OECMAKE_GENERATOR = "Unix Makefiles"
EXTRA_OECMAKE = "-DCMAKE_BUILD_TYPE=Release \
                 -DOPUS_URL=${DL_DIR}/opus-${OPUS_VERSION}.tar.gz \
                 -DOPUS_URL_HASH=SHA256=6ffcb593207be92584df15b32466ed64bbec99109f007c82205f0194572411a1"
