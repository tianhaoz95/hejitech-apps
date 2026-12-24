# Kiln as a generic system image (GSI): Google's arm64 GSI with Kiln as the system's agent shell.
# Flashes onto the `system` partition of a Treble arm64 device whose vendor that Android version
# still supports (see aosp/README.md "Real devices"). First device: Lenovo Yoga Tab 13 (YT-K606F,
# vendor API 30, kernel 4.19), which needs the android14-gsi branch: Android 16 drops 4.19 for
# devices that launched with Android 11.
$(call inherit-product, $(SRC_TARGET_DIR)/product/aosp_arm64.mk)
# aosp_arm64.mk only pulls in the GSI release settings when the product is called aosp_arm64.
$(call inherit-product, $(SRC_TARGET_DIR)/product/gsi_release.mk)
$(call inherit-product, device/heji/kiln/kiln.mk)

# Kiln installs files (its libraries) under /system/priv-app; a GSI may only add to /system.
PRODUCT_ENFORCE_ARTIFACT_PATH_REQUIREMENTS := relaxed

PRODUCT_NAME := kiln_gsi_arm64
PRODUCT_DEVICE := generic_arm64
PRODUCT_BRAND := HEJI
PRODUCT_MODEL := Origami (arm64 GSI)
PRODUCT_MANUFACTURER := HEJI TECH
