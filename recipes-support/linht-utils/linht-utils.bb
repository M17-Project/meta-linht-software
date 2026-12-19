SUMMARY = "Utilities for the LinHT handheld transceiver"
HOMEPAGE = "https://github.com/M17-Project/LinHT-utils"
# Our programs are GPL-3.0-or-later. Compiled in or built beside them: Doom
# (GPL-2.0-or-later), Codec2-mod (LGPL-2.1-only), opus (BSD-3-Clause),
# micro-ecc (BSD-2-Clause), CoreMark (Apache-2.0), GTCRN and m17sig.c (MIT),
# the menu font (OFL-1.1) and sha-2 (Unlicense).
LICENSE = "GPL-3.0-or-later & GPL-2.0-or-later & LGPL-2.1-only & BSD-3-Clause & BSD-2-Clause & Apache-2.0 & MIT & OFL-1.1 & Unlicense"
LIC_FILES_CHKSUM = "file://LICENSE;md5=1ebbd3e34237af26da5dc08a4e440464 \
                    file://doom/doomgeneric/LICENSE;md5=b234ee4d69f5fce4486a80fdaf4a4263 \
                    file://linht-m17/codec2-mod/LICENSE;md5=1803fa9c2c3ce8cb06b4861d75310742 \
                    file://linht-m17/codec2-mod-neural/LICENSE;md5=1803fa9c2c3ce8cb06b4861d75310742 \
                    file://linht-m17/micro-ecc/LICENSE.txt;md5=5660ea7c0fedb3e43cd1bc79497cb8a7 \
                    file://linht-m17/sha-2/LICENSE.md;md5=7c2adbe2f5676dde19f7d5fb000756c9 \
                    file://coremark/LICENSE.md;md5=0a18b17ae63deaa8a595035f668aebe1"

SRC_URI = "gitsm://github.com/M17-Project/LinHT-utils.git;protocol=https;branch=main"
SRCREV = "${AUTOREV}"

S = "${WORKDIR}/git"

inherit systemd

# libtetra and openacelp are static libraries: needed for the build only
DEPENDS = "libgpiod libpredict libsx1255 zeromq liblinht-ctrl alsa-lib raylib cyaml libm17 libm17-t9 sqlite3 systemd libtetra openacelp rade"
RDEPENDS:${PN} = "bash curl libgpiod libpredict libsx1255 zeromq liblinht-ctrl alsa-lib raylib cyaml libm17 libm17-t9 python3-pyyaml python3-pyzmq python3-dbus freedoom rade"

# The postinst of this package enables and restarts every service of this
# list, also on each package update. So not in it:
# - linht-gui-test.service: linht-menu starts it for M17. Enabled it would
#   take over from the menu at boot.
# - linht-first-boot.service: restarted, its script would set up the radio
#   again and reboot. linht-image enables it in the image only.
SYSTEMD_SERVICE:${PN} = "linht-volume-ctrl.service linht-zmq-proxy.service linht-menu.service linht-keypad-dark.service"
SYSTEMD_AUTO_ENABLE = "enable"

# Older images enabled gui_test at boot, on such a radio it would take over
# from the menu. Disabling does not stop a running gui_test. The systemd
# class appends its part to this postinst.
pkg_postinst:${PN}() {
if [ -z "$D" ]; then
    systemctl disable linht-gui-test.service 2>/dev/null || true
fi
}

EXTRA_OEMAKE = ""

# Upstream hardcodes /dev/input/event0 for the keypad, which stopped being
# correct when the i.MX93 BBNSM power key was enabled: that driver is built
# into the kernel and registers its input device during kernel init, so it
# takes event0, while matrix-keypad is a module loaded later and gets event1.
# Repoint the programs at the stable symlink that linht-input-rules
# (meta-linht-hardware) creates. Done with sed rather than a patch because
# SRCREV is AUTOREV.
do_configure:prepend() {
    hits=$(grep -rl '"/dev/input/event0"' ${S} --include='*.c' --include='*.h' || true)
    if [ -z "$hits" ]; then
        bbwarn "linht-utils: no \"/dev/input/event0\" found in the source tree. If upstream changed how the keypad is opened, make sure it still resolves to /dev/input/keypad and drop this do_configure:prepend."
    fi
    for f in $hits; do
        sed -i 's|"/dev/input/event0"|"/dev/input/keypad"|g' "$f"
        bbnote "linht-utils: keypad path in $f repointed to /dev/input/keypad"
    done
}

do_compile() {
    # sx1255-spi
    cd ${S}/sx1255
    ${CC} ${CFLAGS} ${LDFLAGS} -Wall -Wextra -O2 \
         sx1255-spi.c -o sx1255-spi -lgpiod -lsx1255 -lm

    # fb_test
    cd ${S}/tests/fb_test
    ${CC} ${CFLAGS} ${LDFLAGS} -Wall -Wextra -O2 \
         *.c -o fb_test -lpredict -lm


    # zmq_proxy
    cd ${S}/tests/zmq_proxy
    ${CC} ${CFLAGS} ${LDFLAGS} -Wall -Wextra -O2 \
         *.c -o zmq_proxy -lzmq -lasound -lm


    # linht-tx-off
    cd ${S}/tx_off
    ${CC} ${CFLAGS} ${LDFLAGS} -Wall -Wextra -O2 \
         linht-tx-off.c -o linht-tx-off -llinht-ctrl


    # gui_test
    cd ${S}/tests/gui_test 
    ${CC} ${CFLAGS} ${LDFLAGS} -Wall -Wextra -O2 \
         *.c -o gui_test -lm17 -lt9 -lraylib -lsx1255 -lzmq -llinht-ctrl -lcyaml -lsqlite3 -lsystemd -lm -lpthread -ldl -lrt

    # linht-menu: the main menu, uses the text editor of gui_test
    cd ${S}/linht-menu
    ${CC} ${CFLAGS} ${LDFLAGS} -Wall -Wextra -Wno-unused-parameter -O2 -I../tests/gui_test \
         menu.c keypad.c spectrum.c sats.c fart.c demo.c extra.c render3d.c tonegen.c ring.c ../tests/gui_test/sms_edit.c -o linht-menu \
         -lt9 -lraylib -lsystemd -lsqlite3 -lsx1255 -llinht-ctrl -lpredict -lasound -lpthread -lm

    # linht-coremark: the CPU benchmark of EXTRA (submodule, unchanged), on one
    # or both cores (M1, M2)
    cd ${S}/coremark
    ${CC} ${CFLAGS} ${LDFLAGS} -O2 -DMULTITHREAD=2 -DUSE_PTHREAD -DPERFORMANCE_RUN=1 \
         -DITERATIONS=0 -DFLAGS_STR='"-O2"' -Iposix -I. core_list_join.c core_main.c \
         core_matrix.c core_state.c core_util.c posix/core_portme.c -o linht-coremark \
         -lpthread -lrt

    # linht-tetra: TETRA TMO and DMO, started by linht-menu
    cd ${S}/linht-tetra
    ${CC} ${CFLAGS} ${LDFLAGS} -Wall -Wextra -O2 -std=gnu11 \
         linht-tetra.c slots.c mod.c dem.c ../linht-m17/dsp.c ../nr/nr.c ../nr/gtcrn.c -o linht-tetra \
         -ltetra -lopenacelp -lasound -lsx1255 -llinht-ctrl -lpthread -lm

    # linht-m17: M17 voice and SMS, started by gui_test in place of the flowgraph,
    # with Codec2-mod, Codec2-mod-neural (FARGAN, the neural voice, 3.3 MB), and
    # for stream signatures micro-ecc and sha-2 (submodules) and m17sig.c
    # compiled in
    cd ${S}/linht-m17
    NN=codec2-mod-neural
    DNN=$NN/third_party/opus/dnn
    ${CC} ${CFLAGS} ${LDFLAGS} -Wall -Wextra -O2 -std=gnu11 -Icodec2-mod/inc -Imicro-ecc -Isha-2 \
         -DSUPPRESS_PERF_WARNINGS -I$NN/include -I$NN/src -I$NN/model -I$NN/third_party/opus -I$DNN \
         -I$NN/third_party/opus/celt -I$NN/third_party/opus/include -Icodec2-mod/src \
         linht-m17.c rx.c tx.c dsp.c sign.c m17sig.c sha-2/sha-256.c micro-ecc/uECC.c \
         codec2-mod/src/*.c $NN/src/c2fargan.c $NN/src/c2f_features.c $NN/model/fargan_data.c \
         $DNN/fargan.c $DNN/nnet.c $DNN/nnet_default.c $DNN/parse_lpcnet_weights.c ../nr/nr.c ../nr/gtcrn.c -o linht-m17 \
         -lm17 -lzmq -lasound -lsystemd -lsx1255 -llinht-ctrl -lpthread -lm

    # linht-analog: FM, AM, USB and LSB, started by linht-menu, with the
    # filters and resamplers of linht-m17 and the TX correction (DC, DPD) of
    # linht-tetra for SSB
    cd ${S}/linht-analog
    ${CC} ${CFLAGS} ${LDFLAGS} -Wall -Wextra -O2 -std=gnu11 \
         linht-analog.c ../linht-m17/dsp.c ../linht-tetra/mod.c ../nr/nr.c ../nr/gtcrn.c -o linht-analog \
         -lasound -lsx1255 -llinht-ctrl -lpthread -lm

    # linht-rade: RADE V2 of FreeDV, transmit only, started by linht-menu
    cd ${S}/linht-rade
    ${CC} ${CFLAGS} ${LDFLAGS} -Wall -Wextra -O2 -std=gnu11 \
         linht-rade.c ../linht-m17/dsp.c ../linht-tetra/mod.c ../nr/nr.c ../nr/gtcrn.c -o linht-rade \
         -lrade -lasound -lsx1255 -llinht-ctrl -lpthread -lm

    # linht-doom: Doom of EXTRA (doomgeneric, a submodule), with the game data
    # of the recipe freedoom. It takes over the display (linht-doom.service)
    cd ${S}/doom
    oe_runmake CC="${CC}" CFLAGS="${CFLAGS} -O2" LDFLAGS="${LDFLAGS}"

    # linht-siggen: the RF signal generator of EXTRA, started by linht-menu
    cd ${S}/linht-siggen
    ${CC} ${CFLAGS} ${LDFLAGS} -Wall -Wextra -O2 -std=gnu11 \
         linht-siggen.c -o linht-siggen -lasound -lsx1255 -llinht-ctrl -lpthread -lm

    # linht-volume-ctrl: the volume knob (linht-volume-ctrl.service)
    cd ${S}/volume_ctrl
    ${CC} ${CFLAGS} ${LDFLAGS} -Wall -Wextra -O2 -std=gnu11 \
         linht-volume-ctrl.c -o linht-volume-ctrl -lasound -lm

    # linht-cari: the radio as a CARI 2.1 slave (REMOTE in linht-menu), with
    # the TX correction (DC, DPD) of linht-tetra
    cd ${S}/linht-cari
    ${CC} ${CFLAGS} ${LDFLAGS} -Wall -Wextra -O2 -std=gnu11 \
         linht-cari.c ../linht-tetra/mod.c -o linht-cari \
         -lzmq -lasound -lsx1255 -llinht-ctrl -lsystemd -lpthread -lm

    # linht-cal: the measurements of Setup > Calibration (CAL 1-5); its
    # caltab.h gives the tables to the radio programs above, CAL 4 (DPD)
    # uses the transmitters' own correction of linht-tetra/mod.c
    cd ${S}/linht-cal
    ${CC} ${CFLAGS} ${LDFLAGS} -Wall -Wextra -O2 -std=gnu11 \
         linht-cal.c ../linht-tetra/mod.c -o linht-cal \
         -lasound -lsx1255 -llinht-ctrl -lsystemd -lpthread -lm

    # linht-fbmsg: the steps of linht-first-boot under its "preparing" picture
    cd ${S}/linht-fbmsg
    ${CC} ${CFLAGS} ${LDFLAGS} -Wall -Wextra -O2 -std=gnu11 \
         linht-fbmsg.c -o linht-fbmsg

    # linht-power-log: battery power and what the radio does, once a second
    cd ${S}/power_log
    ${CC} ${CFLAGS} ${LDFLAGS} -Wall -Wextra -O2 -std=gnu11 \
         linht-power-log.c -o linht-power-log -lsystemd
}

do_install() {
     # Prepare directory needed by gui_test
     install -d ${D}${localstatedir}/lib/linht

     # install script
     install -Dm 0755 ${WORKDIR}/linht-first-boot.sh ${D}${bindir}/linht-first-boot.sh

     install -d ${D}${bindir}

     # Install programs with original names
     install -m 0755 ${S}/sx1255/sx1255-spi      ${D}${bindir}/
     install -m 0755 ${S}/tests/fb_test/fb_test  ${D}${bindir}/
     install -m 0755 ${S}/tests/zmq_proxy/zmq_proxy ${D}${bindir}/
     install -m 0755 ${S}/tx_off/linht-tx-off   ${D}${bindir}/
     install -m 0755 ${S}/m17_fg/linht-m17-fg  ${D}${bindir}/
     install -m 0755 ${S}/tests/gui_test/gui_test   ${D}${bindir}/
     install -m 0755 ${S}/linht-menu/linht-menu     ${D}${bindir}/
     install -m 0755 ${S}/linht-tetra/linht-tetra   ${D}${bindir}/
     install -m 0755 ${S}/linht-m17/linht-m17       ${D}${bindir}/
     install -m 0755 ${S}/linht-analog/linht-analog ${D}${bindir}/
     install -m 0755 ${S}/volume_ctrl/linht-volume-ctrl ${D}${bindir}/
     install -m 0755 ${S}/scripts/linht-screenshot ${D}${bindir}/
     install -m 0755 ${S}/power_log/linht-power-log ${D}${bindir}/
     install -m 0755 ${S}/linht-cari/linht-cari ${D}${bindir}/
     install -m 0755 ${S}/linht-cal/linht-cal ${D}${bindir}/
     install -m 0755 ${S}/coremark/linht-coremark ${D}${bindir}/
     install -m 0755 ${S}/linht-siggen/linht-siggen ${D}${bindir}/
     install -m 0755 ${S}/doom/linht-doom ${D}${bindir}/
     install -m 0755 ${S}/linht-rade/linht-rade ${D}${bindir}/
     install -D -m 0644 ${S}/doom/linht-doom.service ${D}${systemd_unitdir}/system/linht-doom.service
     install -m 0755 ${S}/linht-fbmsg/linht-fbmsg ${D}${bindir}/
     install -m 0755 ${S}/linht-menu/linht-tle-fetch ${D}${bindir}/

     # Create symlinks with linht- prefix
     ln -sf sx1255-spi  ${D}${bindir}/linht-sx1255-spi
     ln -sf fb_test     ${D}${bindir}/linht-fb_test
     ln -sf zmq_proxy   ${D}${bindir}/linht-zmq_proxy
     ln -sf gui_test    ${D}${bindir}/linht-gui_test

     # Install systemd service files
     install -d ${D}${systemd_unitdir}/system
     install -m 0644 ${WORKDIR}/linht-first-boot.service  ${D}${systemd_unitdir}/system/
     install -m 0644 ${WORKDIR}/linht-volume-ctrl.service ${D}${systemd_unitdir}/system/
     install -m 0644 ${WORKDIR}/linht-zmq-proxy.service   ${D}${systemd_unitdir}/system/
     install -m 0644 ${WORKDIR}/linht-gui-test.service    ${D}${systemd_unitdir}/system/ 
     # the menu and its drop-in for gui_test come with the source: gui_test is
     # the M17 mode of the menu, and the menu comes back when it ends
     install -m 0644 ${S}/linht-menu/linht-menu.service ${D}${systemd_unitdir}/system/
     # the keypad backlight dark from early boot until the menu lights it
     install -m 0644 ${S}/linht-menu/linht-keypad-dark.service ${D}${systemd_unitdir}/system/
     install -d ${D}${systemd_unitdir}/system/linht-gui-test.service.d
     install -m 0644 ${S}/linht-menu/linht-gui-test-menu.conf \
         ${D}${systemd_unitdir}/system/linht-gui-test.service.d/50-linht-menu.conf

     # Full source tree for on-device inspection
     install -d ${D}/root/LinHT-utils
     cp -R ${S}/* ${D}/root/LinHT-utils/
     rm -rf ${D}/root/LinHT-utils/doom/build
}

FILES:${PN} += "/root/LinHT-utils \
                ${systemd_unitdir}/system/linht-first-boot.service \
                ${systemd_unitdir}/system/linht-volume-ctrl.service \
                ${systemd_unitdir}/system/linht-zmq-proxy.service \
                ${systemd_unitdir}/system/linht-gui-test.service \
                ${systemd_unitdir}/system/linht-gui-test.service.d \
                ${systemd_unitdir}/system/linht-menu.service \
                ${systemd_unitdir}/system/linht-doom.service \
                ${systemd_unitdir}/system/linht-keypad-dark.service"               


SRC_URI += "file://linht-first-boot.sh \
            file://linht-first-boot.service \
            file://linht-volume-ctrl.service \
            file://linht-zmq-proxy.service \
            file://linht-gui-test.service"                                     
