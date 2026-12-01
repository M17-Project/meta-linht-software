# Name and version of the LinHT image in /etc/os-release, next to the NXP
# distro fields: IMAGE_ID and IMAGE_VERSION are the os-release(5) fields for
# this. LINHT_VERSION is set by the build (default in conf/layer.conf).
# hostnamectl shows them, and scripts can read them with ". /etc/os-release".
OS_RELEASE_FIELDS:append = " IMAGE_ID IMAGE_VERSION"
IMAGE_ID = "linht"
IMAGE_VERSION = "${LINHT_VERSION}"
