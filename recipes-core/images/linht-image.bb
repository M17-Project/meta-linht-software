DESCRIPTION = "This is the custom LinHT image"

inherit core-image
inherit extrausers

# /etc/buildinfo: the LinHT version and the commit of every layer, so the
# code on a unit can be identified. LINHT_VERSION comes from the build
# configuration (conf/layer.conf has the default).
inherit image-buildinfo
IMAGE_BUILDINFO_VARS:append = " LINHT_VERSION"

# Time zone data: without it timedatectl set-timezone has nothing to choose
# from. The image stays on UTC (DEFAULT_TIMEZONE of tzdata).
IMAGE_INSTALL:append = " tzdata"

# Add user linht with the password linht
EXTRA_USERS_PARAMS = "useradd -u 1200 -d /home/linht -s /bin/sh -p '\$6\$oe3ancwashere\$6./TTGz3AxcuInBHXiDZFdeaRkG.5WjEQfd4lGWNSylIRLLjshUbLeSdBfyLTJ0rh88WW/vc1SJyNjE.aabDO1' linht; \
                      usermod -a -G sudo,audio,dialout,plugdev,shutdown,docker linht;"

# Fix python symlink
ROOTFS_POSTPROCESS_COMMAND += "create_python_symlink; "

create_python_symlink() {
    if [ ! -e ${IMAGE_ROOTFS}/usr/bin/python ]; then
        ln -sf python3 ${IMAGE_ROOTFS}/usr/bin/python
    fi
}

# The GNU Radio flowgraphs the radio programs start (M17 PTT, and the FM and
# AM/SSB receivers of linht-menu) are compiled from .grc to .py here, not on
# the unit at first boot, where it took minutes. grcc is a Python program
# that needs GNU Radio itself with its blocks, so the image's own grcc runs
# under QEMU on the finished root file system. That takes about 6 minutes;
# the results are kept in LINHT_GRCC_CACHE and reused as long as the .grc
# file, the block definitions and grc itself are the same.
#
# The .py files belong to no package: a package update that brings a new
# .grc does not compile it. Run
# "grcc <file>.grc" in /usr/share/linht/grc on the unit then.
inherit qemu python3-dir
DEPENDS += "qemu-native"
LINHT_FLOWGRAPHS ?= "som_m17_ptt som_fm_ctcss som_rx"
LINHT_GRC_DIR = "${datadir}/linht/grc"
LINHT_GRCC_CACHE ?= "${TMPDIR}/cache/linht-grcc"

ROOTFS_POSTPROCESS_COMMAND += "compile_flowgraphs; "

compile_flowgraphs() {
    grc=${IMAGE_ROOTFS}${LINHT_GRC_DIR}
    tmp=${WORKDIR}/grcc
    rm -rf $tmp
    mkdir -p $tmp/home $tmp/out ${LINHT_GRCC_CACHE}

    # what the generated code depends on, besides the flowgraph itself
    tools=$(cd ${IMAGE_ROOTFS} && find ./${datadir}/gnuradio/grc/blocks \
                ./${PYTHON_SITEPACKAGES_DIR}/gnuradio/grc -type f \
                -not -name '*.pyc' -print0 | sort -z | xargs -0 sha256sum | sha256sum | cut -d' ' -f1)

    for fg in ${LINHT_FLOWGRAPHS}; do
        [ -f $grc/$fg.grc ] || bbfatal "compile_flowgraphs: $grc/$fg.grc is not in the image"
        grc_sum=$(sha256sum $grc/$fg.grc | cut -d' ' -f1)
        key=$(echo "$tools $grc_sum" | sha256sum | cut -d' ' -f1)
        cached=${LINHT_GRCC_CACHE}/$fg-$key.py
        if [ ! -s $cached ]; then
            bbnote "compile_flowgraphs: grcc $fg.grc under QEMU"
            # Outside pseudo, so nothing may be written into the root file
            # system: no .pyc files, grc's block cache in a HOME of its own,
            # the result first into the work folder.
            ${@qemu_wrapper_cmdline(d, '${IMAGE_ROOTFS}', ['${IMAGE_ROOTFS}${libdir}', '${IMAGE_ROOTFS}${base_libdir}'])} \
                -E HOME=$tmp/home -E PYTHONDONTWRITEBYTECODE=1 \
                ${IMAGE_ROOTFS}${bindir}/python3 ${IMAGE_ROOTFS}${bindir}/grcc \
                -o $tmp/out $grc/$fg.grc \
                || bbfatal "compile_flowgraphs: grcc failed for $fg.grc"
            [ -s $tmp/out/$fg.py ] || bbfatal "compile_flowgraphs: grcc wrote no $fg.py"
            cp $tmp/out/$fg.py $cached.tmp
            mv $cached.tmp $cached
        else
            bbnote "compile_flowgraphs: $fg.py from the cache"
        fi
        install -m 0755 $cached $grc/$fg.py
    done
    rm -rf $tmp
}

# No first-boot setup and no reboot after it: the image is ready as built.
# The mixer defaults come from linht-audio-defaults.service (linht-utils) when
# there is no stored mixer state, U-Boot's environment from its defaults
# (meta-linht-hardware), and the daemons the radio does not use are not
# started: 90-linht.preset (linht-utils) keeps systemd_preset_all from
# enabling them, and this removes the links their packages made when they
# were installed. :append, so it comes after systemd_preset_all.
ROOTFS_POSTPROCESS_COMMAND:append = " disable_unused_daemons;"

disable_unused_daemons() {
    for u in ofono.service atd.service rpcbind.service rpcbind.socket nfs-statd.service syslogd.service syslog.service; do
        find ${IMAGE_ROOTFS}${sysconfdir}/systemd/system -name "$u" -type l -delete
    done
}

# Image features
IMAGE_FEATURES += " \
    debug-tweaks \
    tools-profile \
    tools-sdk \
    package-management \
    nfs-client \
    tools-debug \
    ssh-server-openssh \
    hwcodecs \
    splash \
"

# Tools
IMAGE_INSTALL += "\
    sudo \
    zsh \
    nano \
    cmake \
    alsa-tools \
    alsa-state \
    alsa-utils \
    alsa-lib \
    pv \
    git \
    htop \
    perf \
    dtc \
    thrift \
    kmscube \
    psplash \
    linht-web \
    linht-utils \
    linht-chargerd \
    fart \
    linht-gnssd \
    rtc1-hctosys \
    linht-usb-gadget \
    linht-usb-only \
    linht-share \
    linht-environment \
    evtest \
    tcpdump \
    iproute2-ss \
    ffmpeg \
    ffmpeg-dev \
    flac \
    flac-dev \
    sox \
    packagegroup-container \
    m17-packet \
    fbida \
    sqlite3 \
    gpsd \
"

IMAGE_INSTALL:append = " \
    e2fsprogs-resize2fs \
    parted \
    util-linux \
    libubootenv-bin \
    u-boot-compulab-env \
"

# The CompuLab default local.conf adds a second network stack and an NTP
# daemon. LinHT uses systemd-networkd, runs no NTP client at all (systemd-conf
# ships 10-linht-no-timesyncd.preset and masks systemd-timesyncd), and
# ModemManager would probe the GNSS UART.
CORE_IMAGE_EXTRA_INSTALL:remove = "networkmanager modemmanager dhcpcd ifupdown ntp"

# The CompuLab default local.conf also adds cl-growfs-rootfs, which grows the
# root partition to the whole eMMC. The LinHT root partition has a fixed size
# (linht-mcm-imx93.wks.in in meta-linht-hardware). Behind it, the unit makes
# a second system partition and the data partition on /home
# (linht-data-partition). linht-update, started from linht-web, writes a new
# system into the partition that is not running and switches to it; a flash
# and an update both keep /home.
CORE_IMAGE_EXTRA_INSTALL:remove = "cl-growfs-rootfs"
IMAGE_INSTALL:append = " linht-data-partition linht-update linht-docker-data"

# linht-update can install the rootfs.tar.zst of this image on a running unit
# (and the wic image, which is what a package of linht-build has). Extended
# attributes in the archive, so files with capabilities are the same after
# an update from it as after a flash (the wic image has them, a plain tar
# has not).
IMAGE_CMD_TAR = "tar --xattrs --xattrs-include='*'"

# Gnuradio stuff
IMAGE_INSTALL += "\
    gnuradio \
    gnuradio-dev \
    gnuradio-gr-utils \
    gr-foo \
    gr-m17 \
"

# Libs
IMAGE_INSTALL += "\
    codec2 \
    codec2-dev \
    libm17 \
    libm17-dev \
    libtalloc \
    libosmocore \
    libosmocore-dev \
    libthrift \
    freetype \
    freetype-dev \
    libsdl2 \
    libsdl2-dev \
    raylib \
    raylib-dev \
    libgpiod \
    libgpiod-dev \
    libpredict \
    libpredict-dev \
    cyaml \
    cyaml-dev \
    lvgl \
    lvgl-dev \
    libsx1255 \
    libsx1255-dev \
    libm17-t9 \
    libm17-t9-dev \
    libtetra \
    libtetra-dev \
    libtetra-staticdev \
    openacelp \
    openacelp-dev \
    openacelp-staticdev \
    libsndfile1 \
    libsndfile1-dev \
    liblinht-ctrl \
    liblinht-ctrl-dev \
    soapyremote \
    soapyaudio \
    linht-soapy \
    zeromq \
    zeromq-dev \
"

# Python Packages
IMAGE_INSTALL += "\
    python3-thrift \
    python3-encodec \
    python3-vocos \
    python3-numpy \
    python3-pip \
    python3-mako \
    python3-pyyaml \
    python3-scipy \
    python3-pybind11 \
    python3-pybind11-dev \
"
