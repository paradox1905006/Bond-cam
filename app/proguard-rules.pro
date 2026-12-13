# Size: shorter class names and one flat package. Safe because everything reached by reflection is kept below.
-repackageclasses ''
-allowaccessmodification

# Room, Hilt, Compose, Media3 and DataStore ship consumer rules.

# kotlinx.serialization: keep generated serializers for the export models.
-keepattributes *Annotation*, InnerClasses
-dontnote kotlinx.serialization.**
-keep,includedescriptorclasses class com.dparadox.bondcam.backup.**$$serializer { *; }
-keepclassmembers class com.dparadox.bondcam.backup.** {
    *** Companion;
}
-keepclasseswithmembers class com.dparadox.bondcam.backup.** {
    kotlinx.serialization.KSerializer serializer(...);
}

# TDLib is called by reflection (org.drinkless.tdlib.JsonClient) and uses JNI.
-keep class org.drinkless.tdlib.** { *; }
-dontwarn org.drinkless.tdlib.**

# FFmpegKit is called by reflection (FfmpegKitToolkit) and its native code calls back into these classes.
-keep class com.arthenica.** { *; }
-dontwarn com.arthenica.**
