#!/usr/bin/env bash
# Debug additions for a GSI system image (ext4) before it goes onto a real device, on Linux without root
# (fuse2fs + debugfs): adb without the on-screen prompt (ro.adb.secure=0 for userdebug, this host's
# key as /adb_keys) and a boot watchdog. If Android hasn't finished booting 7 minutes after post-fs
# and nobody created /dev/origami-nowd (flash_gsi.sh does as soon as adb answers), the watchdog saves
# dmesg, logcat and getprop to /metadata/origami/ and reboots into fastboot: a failed boot then needs
# no one at the device's buttons. Run gsi_overlay.sh on the result to add Origami.
#   scripts/gsi_debug.sh <gsi system.img> <out.img> [size, default 3200M]
set -euo pipefail
SRC=$1 OUT=$2 SIZE=${3:-3200M}
MNT=$(mktemp -d)
trap 'fusermount3 -u "$MNT" 2>/dev/null || true; rmdir "$MNT" 2>/dev/null || true' EXIT
cp --sparse=always "$SRC" "$OUT"
e2fsck -fy "$OUT" >/dev/null || true
resize2fs "$OUT" "$SIZE" >/dev/null
# GSIs share (deduplicate) blocks, which makes the file system read-only; unsharing needs the room.
e2fsck -fy -E unshare_blocks "$OUT" >/dev/null || true
fuse2fs -o fakeroot,rw "$OUT" "$MNT"
S=$MNT/system
printf '\n# Origami debug\nro.adb.secure=0\npersist.sys.usb.config=adb\n' >> "$S/build.prop"
cp "$HOME/.android/adbkey.pub" "$MNT/adb_keys"
cat > "$S/bin/origami-wd.sh" <<'WD'
#!/system/bin/sh
# Origami boot watchdog (scripts/gsi_debug.sh): if Android hasn't finished booting in 7 minutes and
# no one is debugging (/dev/origami-nowd), save logs to /metadata/origami and reboot into fastboot.
sleep 420
[ -e /dev/origami-nowd ] && exit 0
[ "$(getprop sys.boot_completed)" = 1 ] && exit 0
mkdir -p /metadata/origami
dmesg > /metadata/origami/dmesg.txt 2>&1
logcat -d -b all > /metadata/origami/logcat.txt 2>&1
getprop > /metadata/origami/props.txt 2>&1
sync
setprop sys.powerctl reboot,bootloader
sleep 10
reboot bootloader
WD
cat > "$S/etc/init/origami-wd.rc" <<'RC'
service origami_wd /system/bin/sh /system/bin/origami-wd.sh
    user root
    group root
    seclabel u:r:su:s0
    oneshot
    disabled

on post-fs
    start origami_wd
RC
chmod 755 "$S/bin/origami-wd.sh"; chmod 644 "$S/etc/init/origami-wd.rc" "$MNT/adb_keys"
chown 0:0 "$S/bin/origami-wd.sh" "$S/etc/init/origami-wd.rc" "$MNT/adb_keys"
fusermount3 -u "$MNT"
# Labels (the image's file_contexts), and no POSIX ACLs: fuse2fs stores modes it is given as ACLs
# that shut out "other", and then Android can't read the files.
printf 'u:object_r:system_file:s0\0' > "$MNT.sys"; printf 'u:object_r:rootfs:s0\0' > "$MNT.root"
{
  for p in /system/bin/origami-wd.sh /system/etc/init/origami-wd.rc /system/build.prop; do
    printf 'ea_set -f %s %s security.selinux\n' "$MNT.sys" "$p"
    printf 'ea_rm %s system.posix_acl_access system.posix_acl_default\n' "$p"
  done
  printf 'ea_set -f %s /adb_keys security.selinux\nea_rm /adb_keys system.posix_acl_access\n' "$MNT.root"
} | debugfs -w -f - "$OUT" >/dev/null 2>&1 || true
rm -f "$MNT.sys" "$MNT.root"
e2fsck -fy "$OUT" >/dev/null || true
resize2fs -M "$OUT" >/dev/null 2>&1 || true
echo "$OUT: $(du -h --apparent-size "$OUT" | cut -f1)"
