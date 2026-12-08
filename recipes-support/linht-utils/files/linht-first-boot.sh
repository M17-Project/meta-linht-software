#!/bin/sh
set -e

echo "Disable services during setup..."
systemctl disable linht-zmq-proxy.service --now
systemctl disable linht-volume-ctrl.service --now
systemctl disable linht-gui-test.service --now
systemctl disable linht-menu.service --now

echo "Running first-boot script..."
# psplash and its systemd helper run until the boot has finished, which this
# script never lets happen (it reboots at the end): their progress updates
# would redraw the splash over the picture below. Stop both first, the splash
# has nothing more to show. (The unit runs before linht-menu: the menu used
# to start beside this script and switch the backlight off when it was
# stopped, the picture was then drawn on a dark display.)
systemctl stop psplash-systemd.service psplash-start.service 2>/dev/null || true
# the screen of this script: "Preparing LinHT!" and each step with its name,
# a bar and STEP/STEPS (linht-fbmsg, the menu's font, 26 characters fit),
# the old picture if it cannot draw. Never a reason to stop: set -e is on.
STEPS=9
step() {
    echo "Step $1/$STEPS: $2"
    linht-fbmsg "$1" "$STEPS" "$2" 2>/dev/null || true
}
if ! linht-fbmsg 0 "$STEPS" "Starting" 2>/dev/null; then
    fbi -d /dev/fb0 -a -t 2 -noverbose /usr/share/linht/images/preparing.png < /dev/null >&/dev/null 2>&1 || true
fi

echo "Building GRC files..."
cd /usr/share/linht/grc
# M17 PTT, and the receivers of linht-menu: FM, AM/USB/LSB
step 1 "Compiling M17 flowgraph"
grcc /usr/share/linht/grc/som_m17_ptt.grc
step 2 "Compiling FM flowgraph"
grcc /usr/share/linht/grc/som_fm_ctcss.grc
step 3 "Compiling AM/SSB flowgraph"
grcc /usr/share/linht/grc/som_rx.grc

echo "Setting up audio..."
#
# TLV320AIC3100. Only the mono class-D speaker output and the electret on
# MIC1RP are wired; the headphone driver is unused and kept powered down.
#
# NOTE ON SYNTAX: amixer takes bare switch tokens. 'on'/'off' drive a PLAYBACK
# switch and 'cap'/'nocap' a CAPTURE switch. The bracketed forms copied out of
# "amixer contents" output ([on], [off]) are silently ignored with exit 0, and
# 'on' on a capture-only switch such as ADC fails outright. An earlier version
# of this block used both, so every switch here stayed at its reset value: the
# DAC->mixer->speaker path and the ADC were all muted and the radio had no
# audio in either direction. Keep these bare, and keep 'set -e' above so a
# future typo aborts first boot instead of shipping a silent radio.
#
# LEVELS, measured on hardware 2026-11-14. Net output = Speaker Analog + Driver.
#   'Speaker Analog' is a uniform 0.5 dB/step fader: dB = (value - 127) * 0.5
#   default listening level  -13.0 dB  = analog  89 (-19.0 dB) + driver 0 (+6 dB)
#   highest distortion-free  +14.5 dB  = analog 120 ( -3.5 dB) + driver 2 (+18 dB)
# Driver 2 with analog 127 (+18 dB) and driver 3 (+24 dB) were judged too
# loud/distorted then, but with speech peaking at 0 dBFS +24 dB was clean
# (2026-12-05), the knob reaches it now. linht-volume-ctrl fades 'Speaker Analog' and raises
# 'Speaker Driver' only for the top of the range, so the driver gain stays low
# (less amplified noise) at normal listening levels.
amix() { amixer -q -c AUDIO sset "$@"; }

# The AUDIO card is registered by simple-audio-card, which can finish after
# multi-user.target is reached, and this unit has no ordering against it. Wait
# for the card instead of letting 'set -e' abort provisioning half way: the
# services are disabled at the top of this script and ExecStartPost only runs
# on success, so an abort here leaves a board with no GUI and no audio.
step 4 "Waiting for the sound card"
n=0
until amixer -c AUDIO sget 'Speaker Analog' >/dev/null 2>&1; do
    n=$((n + 1))
    if [ "$n" -ge 60 ]; then
        echo "ERROR: sound card AUDIO did not appear within 30s" >&2
        exit 1
    fi
    sleep 0.5
done

step 5 "Setting up audio"
# playback: DAC -> output mixer -> class-D speaker
amix 'DAC' 127                          # 0.0 dB. +3 dB clips the flowgraph digitally
amix 'DAC Left Input'  'Left Data'
amix 'DAC Right Input' 'Off'
amix 'Output Left From Left DAC'   on
amix 'Output Right From Right DAC' off
amix 'Output Left From MIC1LP'  off
amix 'Output Left From MIC1RP'  off
amix 'Output Right From MIC1RP' off
amix 'Speaker Analog' 89
amix 'Speaker Driver' 0 on
amix 'Speaker' on

# headphone output unused
amix 'HP Analog' 0
amix 'HP Driver' 0 off
amix 'HP Left'  off
amix 'HP Right' off
amix 'HP Output Driver Power-On time' '0us'
amix 'HP Output Driver Ramp-up step' '0ms'

# capture: electret on MIC1RP -> Mic PGA -> ADC
amix 'MIC1LM M-Terminal' 'Off'
amix 'MIC1LM P-Terminal' 'Off'
amix 'MIC1LP P-Terminal' 'Off'
amix 'MIC1RP P-Terminal' 'FFR 10 Ohm'
# Mic PGA is set for headroom, not loudness. Measured 2026-11-14 at +12 dB:
#   - The low-frequency content is NOT mains hum. There is no 50 Hz fundamental
#     or harmonic series; the energy sits below 20 Hz (DC offset ~0.006 plus
#     drift) and codec2 band-limits it away. What actually limits gain is
#     impulsive peaks that survive a high-pass (46 dB crest factor).
#   - Worst case measured, USB tethered with the speaker on: raw peak
#     -8.4 dBFS, so ~8 dB of headroom. On battery it is ~11 dB better.
#   - The old value of 99 (+49.5 dB) saturated the ADC outright.
#   - Leaving the speaker output path powered (set above) improves the mic
#     noise floor by ~10 dB in the speech band: with the output mixer powered
#     down DAPM drops the codec bias and the ADC floor rises from -56 to
#     -47 dBFS. Do not disable the output path to save power.
#   - A USB connection to a mains-powered host costs a further ~16 dB in the
#     speech band, so disregard any mic measurement taken while tethered.
# +20 dB was confirmed on air against an external HT. That is close to the
# ceiling: the impulsive peaks leave ~8 dB of headroom at +12 dB when tethered,
# so going much above +20 dB risks clipping them. If more modulation is ever
# needed, add makeup gain in the flowgraph behind a high-pass rather than here
# - the aic31xx driver exposes no HPF, AGC or processing-block control.
amix 'Mic PGA' 40                       # +20.0 dB
amix 'ADC Fine' 3
amix 'ADC' 40 cap                       # 0.0 dB. 'cap', not 'on'

amix 'Volume Soft Stepping' 'disabled'

alsactl store

# A U-Boot environment saved on eMMC survives reflashing and overrides the
# compiled-in defaults, so set the boot settings explicitly
step 6 "Setting up the bootloader"
echo "Setting U-Boot environment..."
set_uboot_env() {
    if [ "$(fw_printenv -n "$1" 2>/dev/null)" != "$2" ]; then
        fw_setenv "$1" "$2" || echo "WARN: could not set U-Boot $1"
    fi
}
set_uboot_env bootdelay 0
set_uboot_env bootlist "emmc_ul sd_ul"
# quiet: the kernel and systemd do not write the boot messages to the serial
# console (115200 baud, every message waited for). Kernel 1.8 -> 0.7 s,
# linht-menu started 7.7 -> 5.0 s after the kernel (2026-12-06). dmesg and
# the journal still have everything; drop quiet in U-Boot to watch a boot.
set_uboot_env root_opt "rootwait rw quiet"

step 7 "Disabling unused services"
echo "Disable unused daemons..."
# ofono (cellular modems), atd (at jobs) and rpcbind (NFS v2/v3 portmapper,
# listens on port 111) come with the base package groups and nfs-client, and
# nothing on the LinHT uses them. Disabled, not removed: an NFS mount by hand
# can still start rpcbind.
systemctl disable --now ofono.service atd.service rpcbind.service rpcbind.socket || true

step 8 "Enabling radio services"
echo "Enable services..."
systemctl enable linht-zmq-proxy.service
systemctl enable linht-volume-ctrl.service
# the menu is the start screen, it starts gui_test for M17
systemctl enable linht-menu.service
systemctl disable linht-first-boot.service

echo "First-boot script completed, disabling service."
step 9 "Done, rebooting"
sleep 1

reboot