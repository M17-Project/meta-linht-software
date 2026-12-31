#!/bin/sh
# linht-usb-only start|stop: the USB addresses only over the USB cable.
#
# linht-web and sshd need no password for connections to the address of
# usb0 (10.17.17.17), because the cable goes to the owner's computer. Linux
# takes packets for any of its addresses on any interface, so a station on
# FART or a Wi-Fi could send to 10.17.17.17 and look like the cable. This
# drops what comes for the USB network on other interfaces. It does not
# touch forwarding: FART's link mode forwards to the laptop in FORWARD.
#
# The network is the one of /etc/systemd/network/20-usb0.network.
NET=10.17.17.0/24
CHAIN=LINHT-USB-ONLY

case "$1" in
start)
    iptables -w -N $CHAIN 2>/dev/null || iptables -w -F $CHAIN || exit 1
    iptables -w -A $CHAIN -i lo -j RETURN &&
        iptables -w -A $CHAIN -i usb0 -j RETURN &&
        iptables -w -A $CHAIN -d $NET -j DROP || exit 1
    iptables -w -C INPUT -j $CHAIN 2>/dev/null || iptables -w -I INPUT 1 -j $CHAIN
    ;;
stop)
    while iptables -w -D INPUT -j $CHAIN 2>/dev/null; do :; done
    iptables -w -F $CHAIN 2>/dev/null
    iptables -w -X $CHAIN 2>/dev/null
    exit 0
    ;;
*)
    echo "usage: linht-usb-only start|stop" >&2
    exit 2
    ;;
esac
