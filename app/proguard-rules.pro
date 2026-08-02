# Shrink, but do not rename.
#
# Ktor starts the application module by resolving it reflectively by name. R8's
# method renaming collapses several methods onto the same short name, the lookup
# then matches more than one, and the embedded server dies on start with
# "IllegalArgumentException: Array has more than one element" — taking the
# foreground service and the whole app down. Verified on an API 23 emulator:
# the minified build crashed on launch, the unminified one did not.
#
# Room, Hilt and kotlinx.serialization all resolve names reflectively too, so
# renaming is a standing hazard for a device that has to run unattended in a
# vending machine. The app is AGPL-3.0, so obfuscation protects nothing anyway.
# Shrinking still does the real work: the APK is a fraction of the debug build.
-dontobfuscate

# Ktor
-keep class io.ktor.** { *; }
-dontwarn io.ktor.**

# The embedded server and its route modules are reached reflectively by Ktor.
-keep class com.yayacash.engine.server.** { *; }

# kotlinx.serialization
-keepattributes *Annotation*, InnerClasses
-dontnote kotlinx.serialization.AnnotationsKt
-keepclassmembers class kotlinx.serialization.json.** { *** Companion; }
-keepclasseswithmembers class kotlinx.serialization.json.** { kotlinx.serialization.KSerializer serializer(...); }
-keep,includedescriptorclasses class com.yayacash.engine.**$$serializer { *; }
-keepclassmembers class com.yayacash.engine.** { *** Companion; }
-keepclasseswithmembers class com.yayacash.engine.** { kotlinx.serialization.KSerializer serializer(...); }

# Room
-keep class * extends androidx.room.RoomDatabase
-keep @androidx.room.Entity class *

# Hilt / Dagger generate and look up components by name.
-keep class dagger.hilt.** { *; }
-keep class * extends dagger.hilt.internal.GeneratedComponent { *; }
-dontwarn dagger.hilt.**

# OkHttp
-dontwarn okhttp3.**
-dontwarn okio.**
