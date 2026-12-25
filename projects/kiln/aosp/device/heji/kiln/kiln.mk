# Everything Kiln adds to a device, independent of the board. Inherit from a device product.
#
# - Kiln is a persistent privileged system app: its process (agent runtime, capability broker,
#   MCP server) starts at boot and is restarted by the system, like SystemUI.
# - Its permissions are pre-granted (default-permissions): Kiln's own broker asks the person per
#   use, so Android asking again would be a second, weaker prompt.
# - No launcher and no stock apps: the Kiln module overrides them (see Android.bp), so Kiln is the
#   only HOME and the person's things are plugins the agent builds.

PRODUCT_PACKAGES += \
    Kiln \
    privapp-permissions-com.hejitech.kiln.xml \
    default-permissions-com.hejitech.kiln.xml \
    com.hejitech.kiln.credentials.xml \
    KilnSettingsOverlay \
    KilnLauncherOverlay \
    KilnFrameworkOverlay \
    KilnTelecomOverlay

# A bundled (system) app's native libraries are not extracted by the package manager, so Kiln's
# (its own JNI libraries, and the ones Node needs) are installed next to the APK, at
# /system/priv-app/Kiln/lib/arm64/. Node itself is the kiln-node binary module (Android.bp),
# because it has to be executable. `scripts/aosp_prebuilt.sh` fills prebuilt/lib/. They are
# prebuilt ELF files, not Soong modules, hence the broken-ELF flag.
BUILD_BROKEN_ELF_PREBUILT_PRODUCT_COPY_FILES := true
PRODUCT_COPY_FILES += \
    $(foreach f,$(filter-out %/libnode.so %/libllama-server.so %/librg.so,$(wildcard device/heji/kiln/prebuilt/lib/arm64/*.so)),\
        $(f):$(TARGET_COPY_OUT_SYSTEM)/priv-app/Kiln/lib/arm64/$(notdir $(f))) \
    $(foreach f,$(wildcard device/heji/kiln/prebuilt/terminal/lib/arm64/*.so),\
        $(f):$(TARGET_COPY_OUT_SYSTEM)/app/OrigamiTerminal/lib/arm64/$(notdir $(f)))

# The agent shell is the product; keep the system honest about it.
PRODUCT_SYSTEM_PROPERTIES += \
    ro.kiln.version=$(shell cat device/heji/kiln/prebuilt/VERSION 2>/dev/null)

# Gesture navigation by default (decision #143): the overlay Android turns on when a user is first
# set up. Settings → System → Navigation still switches to buttons.
PRODUCT_SYSTEM_PROPERTIES += \
    ro.boot.vendor.overlay.theme=com.android.internal.systemui.navbar.gestural
