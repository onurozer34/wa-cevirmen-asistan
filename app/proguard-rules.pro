# AAPT2 automatically generates <init>() keep rules for AndroidManifest.xml components
# (MainActivity, WhatsAppTranslatorAccessibilityService, ApkFileProvider) in aapt_rules.txt,
# and proguard-android-optimize.txt preserves Activity onClick & enum/Parcelable entrypoints.
# Keep this file free of blanket component wildcard rules so R8 full mode can shrink and optimize cleanly.
