# Kiln on AOSP (phase 2)

`device/heji/kiln/` makes Kiln the system instead of an app:

| | Phase 1 (stock phone) | Phase 2 (this product) |
|---|---|---|
| Where Kiln lives | user app, chosen as HOME | `/system/priv-app/Kiln`, the only HOME |
| Process | foreground service, can be killed | `persistent`: started at boot, restarted by the system |
| Android permissions | asked at first use | pre-granted (`default-permissions`); Kiln's broker still asks per use |
| Approval sheets | high-priority notification when in background | come up over anything (`START_ACTIVITIES_FROM_BACKGROUND`, privileged) |
| Other apps | whatever the phone has | none: the Kiln module `overrides` the launcher and stock apps; SystemUI, Settings, PermissionController, the Dialer (emergency calls) and WebView stay |

The APK is the same one phase 1 builds. Node is the `kiln-node` binary module
(`/system/bin/kiln-node`, executable); its libraries and Kiln's own JNI libraries are installed next
to the APK (`/system/priv-app/Kiln/lib/arm64/`), because the package manager doesn't extract a
bundled app's native libraries. Kiln uses `/system/bin/kiln-node` when it exists.

## Build (Linux x86_64 or arm64 host, ~400 GB free, 64 GB RAM recommended)

```sh
# 1. AOSP
mkdir aosp && cd aosp
repo init -u https://android.googlesource.com/platform/manifest -b android-latest-release
repo sync -c -j16

# 2. Kiln's product tree and prebuilt (from this repo, on any machine)
projects/kiln/scripts/aosp_prebuilt.sh                     # release APK + libraries + VERSION
cp -r projects/kiln/aosp/device/heji aosp/device/          # or a symlink

# 3. Build and boot Cuttlefish (arm64 host, e.g. the DGX Spark; on x86_64 use a cf_x86_64 base
#    with an x86_64 Node build: see "Other targets")
source build/envsetup.sh
lunch kiln_cf_arm64-trunk_staging-userdebug
m
launch_cvd --daemon
adb shell cmd package resolve-activity --brief -a android.intent.action.MAIN -c android.intent.category.HOME
```

Then connect to the Cuttlefish web UI (https://localhost:8443) and talk to Kiln. Give it a model in
Settings: a DeepSeek key, or an OpenAI-compatible server reachable from the device.

## Checked without an AOSP build

`scripts/aosp_emulator.sh` lays out exactly what this product installs on the stock AOSP arm64
emulator image (`system-images;android-36;default;arm64-v8a`, test-keys, writable system): the
priv-app with its libraries, both permission files, and the overridden apps removed. Then it
reboots and checks (17 checks, all passing on 2026-12-22): Kiln is a privileged persistent system
app; `/system/bin/kiln-node` runs with its libraries; the privapp permission is granted; the
default permissions are granted to a newly created user (`GRANTED_BY_DEFAULT`, what a real first
boot does); Kiln is the only HOME; no launcher or stock app is left; it runs at boot; the bundled
model starts from `/system/bin/kiln-llama-server` and answers; the system restarts Kiln after
`kill -9`. With a model set in Kiln's Settings, Kiln started dsh through
`kiln-node` as `priv_app` with SELinux enforcing and no denials, and the session came up.

Found on the emulator, now in the product: files copied next to the APK are installed 0644, so
node there can't be exec'd (EACCES); hence the binary module. Default permissions apply when a
user's data is first set up, not on a later reboot. The framework has to be stopped to replace
the APK (the persistent process keeps the old one mapped).

`adb remount` keeps the writable /system layer in the spare space of the image's `super`
partition: ~300 MB in the stock image, too little for the 1.1 GB model. So the check boots a copy
of the image (`~/.android/kiln-sysimg`, an APFS clone of the SDK's) whose super is 5 GiB bigger:
`scripts/grow_super.py` rewrites the GPT entry and the dynamic-partition (liblp) tables and
nothing else, so Google's signed partitions and their verified-boot hashes are untouched. The
system APK is built without the model inside (`aosp_prebuilt.sh` passes `-PkilnSystem`); the model
is installed next to it like the other libraries.

What that does **not** cover: the `m` build itself (Soong parsing `Android.bp`, the
`PRODUCT_COPY_FILES` wildcard, the `overrides` list against the packages that AOSP release
actually ships), SELinux in an enforcing user build, and Cuttlefish's own boot.

## Next steps

- Broker as a real system service: move the capability broker out of the app process into a
  `system_server`-side service (`IKilnBroker`) so plugins' permissions are enforced by the OS, not
  by Kiln's process.
- A `kiln` SELinux domain instead of `priv_app`, allowing exec of node from the APK's lib
  directory only.
- Physical device: an unlockable phone with AOSP support (Pixel), same product on its board config.

## Other targets

`kiln.mk` is board-independent: inherit it from any device product. The Node build is arm64 only
(`runtime/node.lock`); an x86_64 target needs Termux's x86_64 packages in the lock and in
`build_runtime.sh`.
