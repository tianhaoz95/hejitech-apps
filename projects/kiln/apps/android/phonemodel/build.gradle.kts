// The Play edition's quick-actions model (LFM3 Omni 2B, ~1.1 GB): a fast-follow asset pack, downloaded
// by Play right after install (decision #98). The OS edition and sideloaded APKs carry it as a jniLib.
plugins { alias(libs.plugins.android.asset.pack) }

assetPack {
    packName.set("phonemodel")
    dynamicDelivery { deliveryType.set("fast-follow") }
}

apply(from = "../models.gradle")
extra["modelFiles"] = listOf("libkilnmodel.so")
