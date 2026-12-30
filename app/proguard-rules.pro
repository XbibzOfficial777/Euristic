# Euristic R8 rules. Most libraries ship consumer rules; the entries below
# cover reflection/serialization surfaces R8 cannot see.

# App entry points referenced from the manifest / system.
-keep class com.app.euristic.playback.EuristicPlaybackService { *; }
-keep class com.app.euristic.widget.EuristicWidgetProvider { *; }
-keep class com.app.euristic.EuristicApp { *; }

# Persisted enums are stored by name (Room, DataStore, JSON backup, proto).
-keepclassmembers enum * {
    public static **[] values();
    public static ** valueOf(java.lang.String);
}
-keepnames class com.app.euristic.data.SongSource
-keepnames class com.app.euristic.data.DataSaverMode
-keepnames class com.app.euristic.data.AudioQualityPref
-keepnames class com.app.euristic.shared.StreakLevel

# WebView JavaScript bridges (login/import flows) are called by name.
-keepclassmembers class * {
    @android.webkit.JavascriptInterface <methods>;
}

# Protocol Buffers lite generated code (backup/settings/streak payloads).
-keep class com.app.euristic.data.proto.** { *; }
-dontwarn com.google.protobuf.**

# AutoValue generated value objects are instantiated by name from factories.
-keep class com.app.euristic.util.AutoValue_* { *; }

# Dagger generated components are referenced from EuristicApp.
-keep class com.app.euristic.di.Dagger* { *; }
-dontwarn dagger.**

# Room 3 generated database implementation.
-keep class com.app.euristic.data.EuristicDatabase_Impl { *; }
-dontwarn androidx.room3.**
-dontwarn androidx.sqlite.**

# kotlinx.serialization generated serializers.
-keepattributes *Annotation*, InnerClasses, EnclosingMethod, Signature
-keepclassmembers class **$$serializer { *; }
-dontwarn kotlinx.serialization.**

# Annotation-only libraries are compileOnly; silence references from
# third-party bytecode that mentions them.
-dontwarn org.jetbrains.annotations.**
-dontwarn org.jspecify.**
-dontwarn org.checkerframework.**
-dontwarn com.google.errorprone.annotations.**
-dontwarn com.google.j2objc.annotations.**
-dontwarn javax.annotation.**
-dontwarn jakarta.inject.**
-dontwarn org.conscrypt.**
-dontwarn org.bouncycastle.**
-dontwarn org.openjsse.**

# Kuromoji loads dictionary resources by name; ONNX Runtime uses JNI.
-keep class com.atilika.kuromoji.** { *; }
-keep class ai.onnxruntime.** { *; }
-dontwarn ai.onnxruntime.**

# Auto-updater: WorkManager persists the worker class name in its database,
# and the download service / install receiver are entered from the manifest
# and PendingIntents; keep their names stable under R8.
-keep class com.app.euristic.update.UpdateCheckWorker { *; }
-keep class com.app.euristic.update.UpdateDownloadService { *; }
-keep class com.app.euristic.update.UpdateInstallReceiver { *; }
-keepnames enum com.app.euristic.update.UpdateError

# Anti-modification hardening (2026-12-30): flatten packages and
# strip source file/line info so a decompiled release is harder to
# patch. Keep rules above still protect reflection surfaces.
-repackageclasses ''
-allowaccessmodification
-renamesourcefileattribute SourceFile
-keepattributes SourceFile,LineNumberTable
