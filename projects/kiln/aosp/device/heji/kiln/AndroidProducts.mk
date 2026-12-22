# Kiln: an agent-native phone OS on AOSP. Phase 2 target: Cuttlefish arm64 (runs on an arm64
# Linux host such as the DGX Spark: `launch_cvd`). See projects/kiln/aosp/README.md.
PRODUCT_MAKEFILES := \
    $(LOCAL_DIR)/kiln_cf_arm64.mk

COMMON_LUNCH_CHOICES := \
    kiln_cf_arm64-trunk_staging-userdebug
