SUMMARY = "LinHT web interface"
DESCRIPTION = "The web interface of the LinHT radio: transceiver, settings, services, terminal, files and system update"
HOMEPAGE = "https://github.com/M17-Project/linht-web"
LICENSE = "AGPL-3.0-only"
LIC_FILES_CHKSUM = "file://LICENSE;md5=4ae09d45eac4aa08d013b5f2e01c67f6"

SRC_URI = "git://github.com/M17-Project/linht-web.git;protocol=https;branch=main \
           file://linht-web.service"

SRCREV = "${AUTOREV}"
S = "${WORKDIR}/git"

DEPENDS = "go-native"
# sqlite3: the channels and contacts
RDEPENDS:${PN} = "systemd sqlite3"

inherit systemd

SYSTEMD_SERVICE:${PN} = "linht-web.service"
SYSTEMD_AUTO_ENABLE:${PN} = "enable"

# Everything the program needs is in vendor/, nothing is downloaded. The page
# is built into the program.
do_compile() {
    export GOOS=linux
    export GOARCH=arm64
    export CGO_ENABLED=0
    export GOFLAGS=-mod=vendor
    export GOPROXY=off
    export GOTOOLCHAIN=local
    export GOCACHE=${WORKDIR}/go-cache
    export GOPATH=${WORKDIR}/go

    cd ${S}
    go build -trimpath -ldflags "-s -w" -o ${WORKDIR}/build/linht-web .
}

do_install() {
    install -d ${D}/opt/linht-web
    install -m 0755 ${WORKDIR}/build/linht-web ${D}/opt/linht-web/linht-web

    install -d ${D}${systemd_system_unitdir}
    install -m 0644 ${WORKDIR}/linht-web.service ${D}${systemd_system_unitdir}/
}

FILES:${PN} = "/opt/linht-web/* \
               ${systemd_system_unitdir}/linht-web.service"

INSANE_SKIP:${PN} = "already-stripped"
