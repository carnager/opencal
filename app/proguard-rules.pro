# Everything is referenced from the manifest or Compose, which R8 already keeps.

# The QR code scanner (ML Kit) wires itself up by reflection; R8's full mode strips what it looks
# up and the scanner crashes as soon as it is created.
-keep class com.google.mlkit.** { *; }
-keep class com.google.android.gms.internal.mlkit_code_scanner.** { *; }
