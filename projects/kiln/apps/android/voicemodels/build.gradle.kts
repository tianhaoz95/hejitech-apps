// The Play edition's speech models (Moonshine for listening, Kokoro for Origami's voice, ~320 MB):
// a fast-follow asset pack (decision #98). The OS edition and sideloaded APKs carry them as jniLibs.
plugins { alias(libs.plugins.android.asset.pack) }

assetPack {
    packName.set("voicemodels")
    dynamicDelivery { deliveryType.set("fast-follow") }
}

apply(from = "../models.gradle")
extra["modelFiles"] = listOf("libkilnstt-*.so", "libkilntts-*.so")
