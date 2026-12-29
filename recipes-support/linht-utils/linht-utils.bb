SUMMARY = "Utilities for the LinHT handheld transceiver"
HOMEPAGE = "https://github.com/M17-Project/LinHT-utils"
# Our programs are GPL-3.0-or-later. Compiled in or built beside them: Doom
# (GPL-2.0-or-later), Codec2-mod (LGPL-2.1-only), OpenACELP-neural (GPL-3.0-or-later), opus (BSD-3-Clause),
# micro-ecc (BSD-2-Clause), CoreMark (Apache-2.0), GTCRN, m17sig.c and ft8_lib (MIT),
# the menu font (OFL-1.1), sha-2 and tinier-aes (Unlicense).
LICENSE = "GPL-3.0-or-later & GPL-2.0-or-later & LGPL-2.1-only & BSD-3-Clause & BSD-2-Clause & Apache-2.0 & MIT & OFL-1.1 & Unlicense"
LIC_FILES_CHKSUM = "file://LICENSE;md5=1ebbd3e34237af26da5dc08a4e440464 \
                    file://doom/doomgeneric/LICENSE;md5=b234ee4d69f5fce4486a80fdaf4a4263 \
                    file://linht-m17/codec2-mod/LICENSE;md5=1803fa9c2c3ce8cb06b4861d75310742 \
                    file://linht-m17/codec2-mod-neural/LICENSE;md5=1803fa9c2c3ce8cb06b4861d75310742 \
                    file://linht-tetra/OpenACELP-neural/LICENSE;md5=1ebbd3e34237af26da5dc08a4e440464 \
                    file://linht-m17/micro-ecc/LICENSE.txt;md5=5660ea7c0fedb3e43cd1bc79497cb8a7 \
                    file://linht-m17/sha-2/LICENSE.md;md5=7c2adbe2f5676dde19f7d5fb000756c9 \
                    file://linht-m17/tinier-aes/LICENSE;md5=d88e9e08385d2a17052dac348bde4bc1 \
                    file://linht-ft8/ft8_lib/LICENSE;md5=e8aa82125220ad2d6c9e815f1484aa71 \
                    file://linht-ft8/rtlsdr-wsprd/LICENSE;md5=1ebbd3e34237af26da5dc08a4e440464 \
                    file://coremark/LICENSE.md;md5=0a18b17ae63deaa8a595035f668aebe1"

SRC_URI = "gitsm://github.com/M17-Project/LinHT-utils.git;protocol=https;branch=main"
SRCREV = "${AUTOREV}"

S = "${WORKDIR}/git"

inherit systemd

# libtetra is a static library: needed for the build only. OpenACELP comes
# with OpenACELP-neural (submodule of linht-tetra), compiled in
DEPENDS = "fftw flac libgpiod libpredict libsx1255 zeromq liblinht-ctrl alsa-lib raylib libm17 libm17-t9 sqlite3 systemd libtetra rade"
RDEPENDS:${PN} = "libflac bash curl libgpiod libpredict libsx1255 zeromq liblinht-ctrl alsa-lib raylib libm17 libm17-t9 python3-pyyaml python3-pyzmq python3-dbus freedoom rade"

# The postinst of this package enables and restarts every service of this
# list, also on each package update. linht-audio-defaults.service then does
# nothing: it runs only while no mixer state is stored.
SYSTEMD_SERVICE:${PN} = "linht-audio-defaults.service linht-volume-ctrl.service linht-zmq-proxy.service linht-menu.service linht-keypad-dark.service"
SYSTEMD_AUTO_ENABLE = "enable"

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
    # linht-sx1255-spi: the registers of the SX1255 from the command line
    cd ${S}/sx1255
    ${CC} ${CFLAGS} ${LDFLAGS} -Wall -Wextra -O2 \
         sx1255-spi.c -o linht-sx1255-spi -lgpiod -lsx1255 -lm

    # linht-zmq-proxy: the I/Q samples of the SX1255 over ZMQ
    cd ${S}/zmq_proxy
    ${CC} ${CFLAGS} ${LDFLAGS} -Wall -Wextra -O2 \
         *.c -o linht-zmq-proxy -lzmq -lasound -lm


    # linht-tx-off
    cd ${S}/tx_off
    ${CC} ${CFLAGS} ${LDFLAGS} -Wall -Wextra -O2 \
         linht-tx-off.c -o linht-tx-off -llinht-ctrl


    # linht-menu: the main menu
    cd ${S}/linht-menu
    ${CC} ${CFLAGS} ${LDFLAGS} -Wall -Wextra -Wno-unused-parameter -O2 \
         menu.c keypad.c spectrum.c sats.c fart.c demo.c extra.c render3d.c tonegen.c ring.c racer.c racer_snd.c sms_edit.c log.c -o linht-menu \
         -lt9 -lraylib -lsystemd -lsqlite3 -lsx1255 -llinht-ctrl -lpredict -lasound -lpthread -lm

    # linht-coremark: the CPU benchmark of EXTRA (submodule, unchanged), on one
    # or both cores (M1, M2)
    cd ${S}/coremark
    ${CC} ${CFLAGS} ${LDFLAGS} -O2 -DMULTITHREAD=2 -DUSE_PTHREAD -DPERFORMANCE_RUN=1 \
         -DITERATIONS=0 -DFLAGS_STR='"-O2"' -Iposix -I. core_list_join.c core_main.c \
         core_matrix.c core_state.c core_util.c posix/core_portme.c -o linht-coremark \
         -lpthread -lrt

    # linht-tetra: TETRA TMO and DMO, started by linht-menu, with
    # OpenACELP-neural (submodule, FARGAN, the neural voice, 16 kHz) and the
    # OpenACELP and Opus FARGAN runtime it carries compiled in
    cd ${S}/linht-tetra
    OAN=OpenACELP-neural
    OA=$OAN/third_party/openacelp
    ODNN=$OAN/third_party/opus/dnn
    ${CC} ${CFLAGS} ${LDFLAGS} -Wall -Wextra -O2 -std=gnu17 -DSUPPRESS_PERF_WARNINGS \
         -I$OA/include -I$OAN/include -I$OA/src -I$OAN/src -I$OAN/model -I$OAN/third_party/opus -I$ODNN \
         -I$OAN/third_party/opus/celt -I$OAN/third_party/opus/include \
         linht-tetra.c slots.c mod.c dem.c ../linht-m17/dsp.c ../nr/nr.c ../nr/gtcrn.c \
         $OA/src/oa_bits.c $OA/src/oa_dec.c $OA/src/oa_dsp.c $OA/src/oa_enc.c $OA/src/oa_tables_tetra.c \
         $OAN/src/oafargan.c $OAN/src/tetra_feat.c $OAN/model/fargan_data.c \
         $ODNN/fargan.c $ODNN/nnet.c $ODNN/nnet_default.c $ODNN/parse_lpcnet_weights.c -o linht-tetra \
         -ltetra -lasound -lsx1255 -llinht-ctrl -lpthread -lm

    # linht-sonde: RS41 radiosondes (RADIO > RS41), receive only, started by linht-menu
    cd ${S}/linht-sonde
    ${CC} ${CFLAGS} ${LDFLAGS} -Wall -Wextra -O2 -std=gnu11 \
         linht-sonde.c rs41.c rs41_dem.c -o linht-sonde \
         -lasound -lsx1255 -llinht-ctrl -lm

    # linht-ft8: FT8, FT4 and WSPR (RADIO > FT8), receive only, started by
    # linht-menu, with kgoba's ft8_lib (submodule, MIT) and WSJT-X's wsprd in
    # rtlsdr-wsprd's library form (submodule, GPL-3.0, needs fftw) compiled in
    cd ${S}/linht-ft8
    F=ft8_lib
    W=rtlsdr-wsprd/wsprd
    ${CC} ${CFLAGS} ${LDFLAGS} -Wall -Wextra -O2 -std=gnu11 -I$F -I$W \
         linht-ft8.c usb.c ftx_rx.c wspr_rx.c $F/ft8/constants.c $F/ft8/crc.c $F/ft8/decode.c $F/ft8/encode.c \
         $F/ft8/ldpc.c $F/ft8/message.c $F/ft8/text.c $F/common/monitor.c $F/fft/kiss_fft.c $F/fft/kiss_fftr.c \
         $W/wsprd.c $W/wsprd_utils.c $W/wsprsim_utils.c $W/fano.c $W/tab.c $W/nhash.c \
         -o linht-ft8 -lasound -lsx1255 -llinht-ctrl -lfftw3f -lpthread -lm

    # linht-m17: M17 voice and SMS, started by linht-menu in place of the flowgraph,
    # with Codec2-mod, Codec2-mod-neural (FARGAN, the neural voice, 3.3 MB), and
    # for stream signatures micro-ecc and sha-2 (submodules) and m17sig.c,
    # for encryption m17crypt.c and tinier-aes (submodule, AES) compiled in
    cd ${S}/linht-m17
    NN=codec2-mod-neural
    DNN=$NN/third_party/opus/dnn
    ${CC} ${CFLAGS} ${LDFLAGS} -Wall -Wextra -O2 -std=gnu11 -Icodec2-mod/inc -Imicro-ecc -Isha-2 -Itinier-aes \
         -DSUPPRESS_PERF_WARNINGS -I$NN/include -I$NN/src -I$NN/model -I$NN/third_party/opus -I$DNN \
         -I$NN/third_party/opus/celt -I$NN/third_party/opus/include -Icodec2-mod/src \
         linht-m17.c rx.c tx.c dsp.c sign.c m17sig.c m17crypt.c sha-2/sha-256.c micro-ecc/uECC.c \
         tinier-aes/aes.c \
         codec2-mod/src/*.c $NN/src/c2fargan.c $NN/src/c2f_features.c $NN/model/fargan_data.c \
         $DNN/fargan.c $DNN/nnet.c $DNN/nnet_default.c $DNN/parse_lpcnet_weights.c ../nr/nr.c ../nr/gtcrn.c -o linht-m17 \
         -lm17 -lzmq -lasound -lsystemd -lsx1255 -llinht-ctrl -lpthread -lm

    # linht-analog: FM, AM, USB and LSB, started by linht-menu, with the
    # filters and resamplers of linht-m17 and the TX correction (DC, DPD) of
    # linht-tetra for SSB. Its receiver is rx.c, which linht-digital shares
    cd ${S}/linht-analog
    ${CC} ${CFLAGS} ${LDFLAGS} -Wall -Wextra -O2 -std=gnu11 \
         linht-analog.c rx.c ../linht-m17/dsp.c ../linht-tetra/mod.c ../nr/nr.c ../nr/gtcrn.c -o linht-analog \
         -lasound -lsx1255 -llinht-ctrl -lpthread -lm

    # linht-digital: a program per receive-only data and digital voice mode,
    # linht-analog's receiver with that mode's decoder: linht-dapnet,
    # linht-aprs, linht-dmr, linht-ysf, linht-nxdn, linht-dstar, linht-dpmr
    cd ${S}/linht-digital
    for p in dapnet aprs dmr ysf nxdn dstar dpmr; do
        ${CC} ${CFLAGS} ${LDFLAGS} -Wall -Wextra -O2 -std=gnu11 -DLINHT_$(echo $p | tr a-z A-Z) \
             linht-digital.c ../linht-analog/rx.c ../linht-m17/dsp.c -o linht-$p \
             -lasound -lsx1255 -llinht-ctrl -lpthread -lm
    done

    # linht-rade: RADE V2 of FreeDV, started by linht-menu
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
    # the TX correction (DC, DPD) of linht-tetra and FLAC baseband
    cd ${S}/linht-cari
    ${CC} ${CFLAGS} ${LDFLAGS} -Wall -Wextra -O2 -std=gnu11 \
         linht-cari.c ../linht-tetra/mod.c -o linht-cari \
         -lzmq -lFLAC -lasound -lsx1255 -llinht-ctrl -lsystemd -lpthread -lm

    # linht-cal: the measurements of Setup > Calibration (CAL 1-5); its
    # caltab.h gives the tables to the radio programs above, CAL 4 (DPD)
    # uses the transmitters' own correction of linht-tetra/mod.c
    cd ${S}/linht-cal
    ${CC} ${CFLAGS} ${LDFLAGS} -Wall -Wextra -O2 -std=gnu11 \
         linht-cal.c ../linht-tetra/mod.c -o linht-cal \
         -lasound -lsx1255 -llinht-ctrl -lsystemd -lpthread -lm

    # linht-fbmsg: a message with a bar under a picture (linht-update)
    cd ${S}/linht-fbmsg
    ${CC} ${CFLAGS} ${LDFLAGS} -Wall -Wextra -O2 -std=gnu11 \
         linht-fbmsg.c -o linht-fbmsg

    # linht-clock: sets the clock and the RTC once, for linht-menu and linht-web
    cd ${S}/linht-clock
    ${CC} ${CFLAGS} ${LDFLAGS} -Wall -Wextra -O2 -std=gnu11 \
         linht-clock.c ../gnssd/tty.c -o linht-clock -lm

    # linht-power-log: battery power and what the radio does, once a second
    cd ${S}/power_log
    ${CC} ${CFLAGS} ${LDFLAGS} -Wall -Wextra -O2 -std=gnu11 \
         linht-power-log.c -o linht-power-log -lsystemd
}

do_install() {
     # the data of linht-menu: its state, the messages, the ringtones
     install -d ${D}${localstatedir}/lib/linht

     # install script
     install -Dm 0755 ${WORKDIR}/linht-audio-defaults.sh ${D}${bindir}/linht-audio-defaults.sh

     install -d ${D}${bindir}

     install -m 0755 ${S}/sx1255/linht-sx1255-spi ${D}${bindir}/
     install -m 0755 ${S}/zmq_proxy/linht-zmq-proxy ${D}${bindir}/
     install -m 0755 ${S}/tx_off/linht-tx-off   ${D}${bindir}/
     install -m 0755 ${S}/m17_fg/linht-m17-fg  ${D}${bindir}/
     install -m 0755 ${S}/linht-menu/linht-menu     ${D}${bindir}/
     install -m 0755 ${S}/linht-tetra/linht-tetra   ${D}${bindir}/
     install -m 0755 ${S}/linht-sonde/linht-sonde   ${D}${bindir}/
     install -m 0755 ${S}/linht-ft8/linht-ft8       ${D}${bindir}/
     install -m 0755 ${S}/linht-m17/linht-m17       ${D}${bindir}/
     install -m 0755 ${S}/linht-analog/linht-analog ${D}${bindir}/
     for p in dapnet aprs dmr ysf nxdn dstar dpmr; do
         install -m 0755 ${S}/linht-digital/linht-$p ${D}${bindir}/
     done
     install -m 0755 ${S}/volume_ctrl/linht-volume-ctrl ${D}${bindir}/
     install -m 0755 ${S}/scripts/linht-screenshot ${D}${bindir}/
     install -m 0755 ${S}/power_log/linht-power-log ${D}${bindir}/
     install -m 0755 ${S}/linht-clock/linht-clock ${D}${bindir}/
     install -m 0755 ${S}/linht-cari/linht-cari ${D}${bindir}/
     install -m 0755 ${S}/linht-cal/linht-cal ${D}${bindir}/
     install -m 0755 ${S}/coremark/linht-coremark ${D}${bindir}/
     # the same for the Cortex-M33 (EXTRA), built on a PC: an ELF file that
     # remoteproc loads. Not executable, so it is not stripped here
     install -D -m 0644 ${S}/coremark-m33/linht-coremark-m33.fw \
         ${D}${nonarch_base_libdir}/firmware/linht-coremark-m33.fw
     install -m 0755 ${S}/linht-siggen/linht-siggen ${D}${bindir}/
     install -m 0755 ${S}/doom/linht-doom ${D}${bindir}/
     install -m 0755 ${S}/linht-rade/linht-rade ${D}${bindir}/
     install -D -m 0644 ${S}/doom/linht-doom.service ${D}${systemd_unitdir}/system/linht-doom.service
     install -m 0755 ${S}/linht-fbmsg/linht-fbmsg ${D}${bindir}/
     install -m 0755 ${S}/linht-menu/linht-tle-fetch ${D}${bindir}/

     # Install systemd service files
     install -d ${D}${systemd_unitdir}/system
     install -m 0644 ${WORKDIR}/linht-audio-defaults.service ${D}${systemd_unitdir}/system/
     install -Dm 0644 ${WORKDIR}/90-linht.preset ${D}${systemd_unitdir}/system-preset/90-linht.preset
     install -m 0644 ${WORKDIR}/linht-volume-ctrl.service ${D}${systemd_unitdir}/system/
     install -m 0644 ${WORKDIR}/linht-zmq-proxy.service   ${D}${systemd_unitdir}/system/
     # the service of the menu comes with the source
     install -m 0644 ${S}/linht-menu/linht-menu.service ${D}${systemd_unitdir}/system/
     # the keypad backlight dark from early boot until the menu lights it
     install -m 0644 ${S}/linht-menu/linht-keypad-dark.service ${D}${systemd_unitdir}/system/

     # The source for on-device inspection, without the test programs
     install -d ${D}/root/LinHT-utils
     cp -R ${S}/* ${D}/root/LinHT-utils/
     rm -rf ${D}/root/LinHT-utils/doom/build ${D}/root/LinHT-utils/tests
}

# linht-coremark-m33.fw is code for the Cortex-M33, not for the A55 cores
INSANE_SKIP:${PN} += "arch"

FILES:${PN} += "/root/LinHT-utils \
                ${nonarch_base_libdir}/firmware/linht-coremark-m33.fw \
                ${systemd_unitdir}/system/linht-audio-defaults.service \
                ${systemd_unitdir}/system-preset/90-linht.preset \
                ${systemd_unitdir}/system/linht-volume-ctrl.service \
                ${systemd_unitdir}/system/linht-zmq-proxy.service \
                ${systemd_unitdir}/system/linht-menu.service \
                ${systemd_unitdir}/system/linht-doom.service \
                ${systemd_unitdir}/system/linht-keypad-dark.service"               


SRC_URI += "file://90-linht.preset \
            file://linht-audio-defaults.sh \
            file://linht-audio-defaults.service \
            file://linht-volume-ctrl.service \
            file://linht-zmq-proxy.service"                                     
