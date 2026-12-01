#!/bin/sh
# linht-usb-gadget: the USB network of the LinHT, a configfs gadget with a
# single NCM configuration.
#
# One configuration only: the kernel's g_ether offered RNDIS and CDC ECM
# side by side, and the host picked one or the other from boot to boot.
# NCM works without extra drivers on Linux (cdc_ncm), macOS and Windows 10
# (2004 and later) and 11.
#
# The MAC addresses come from the chip serial number of the i.MX93, so they
# stay the same on every boot and differ between units. Both are locally
# administered unicast addresses: 02:... on the LinHT (usb0), 06:... on the
# host, which names its interface after it (enx06...).
#
# The network interface is usb0, configured by 20-usb0.network.

set -e

G=/sys/kernel/config/usb_gadget/linht

UDC=$(ls /sys/class/udc 2>/dev/null | head -n 1)
if [ -z "$UDC" ]; then
    echo "linht-usb-gadget: no USB device controller" >&2
    exit 1
fi

# Already set up (service restarted), nothing to do.
if [ -e "$G/UDC" ] && [ -n "$(cat "$G/UDC")" ]; then
    exit 0
fi

# A kernel with the built-in g_ether holds the controller: leave it alone.
if [ -n "$(cat "/sys/class/udc/$UDC/function" 2>/dev/null)" ]; then
    echo "linht-usb-gadget: $UDC is used by $(cat "/sys/class/udc/$UDC/function"), not set up" >&2
    exit 0
fi

SERIAL=$(cat /sys/devices/soc0/serial_number 2>/dev/null || true)
[ -n "$SERIAL" ] || SERIAL=$(cat /etc/machine-id)

# Five bytes from a hash of the serial, as aa:bb:cc:dd:ee
H=$(printf '%s' "$SERIAL" | sha256sum | cut -c1-10 | sed 's/../&:/g; s/:$//')
DEV_ADDR="02:$H"
HOST_ADDR="06:$H"

mkdir -p "$G"
cd "$G"

echo 0x1d6b > idVendor          # Linux Foundation
echo 0x0104 > idProduct         # Multifunction Composite Gadget
echo 0x0100 > bcdDevice
echo 0x0200 > bcdUSB

mkdir -p strings/0x409
echo "$SERIAL" > strings/0x409/serialnumber
echo "M17 Project" > strings/0x409/manufacturer
echo "LinHT" > strings/0x409/product

mkdir -p configs/c.1/strings/0x409
echo "NCM network" > configs/c.1/strings/0x409/configuration
echo 250 > configs/c.1/MaxPower

mkdir -p functions/ncm.usb0
echo "$DEV_ADDR" > functions/ncm.usb0/dev_addr
echo "$HOST_ADDR" > functions/ncm.usb0/host_addr
ln -s functions/ncm.usb0 configs/c.1/

echo "$UDC" > UDC
echo "linht-usb-gadget: NCM on $UDC, $(cat functions/ncm.usb0/ifname) $DEV_ADDR, host $HOST_ADDR"
