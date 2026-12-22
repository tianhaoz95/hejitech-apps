# Cuttlefish arm64 phone, with Kiln as the system's agent shell instead of a launcher and apps.
$(call inherit-product, device/google/cuttlefish/vsoc_arm64_only/phone/aosp_cf.mk)
$(call inherit-product, device/heji/kiln/kiln.mk)

PRODUCT_NAME := kiln_cf_arm64
PRODUCT_DEVICE := vsoc_arm64_only
PRODUCT_BRAND := HEJI
PRODUCT_MODEL := Kiln (Cuttlefish arm64)
PRODUCT_MANUFACTURER := HEJI TECH
