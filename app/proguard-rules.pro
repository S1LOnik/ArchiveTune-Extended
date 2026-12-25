# Add project specific ProGuard rules here.
# You can control the set of applied configuration files using the
# proguardFiles setting in build.gradle.kts.
#
# For more details, see
#   http://developer.android.com/guide/developing/tools/proguard.html

# If your project uses WebView with JS, uncomment the following
# and specify the fully qualified class name to the JavaScript interface
# class:
#-keepclassmembers class fqcn.of.javascript.interface.for.webview {
#   public *;
#}

# NOTE: `-dontobfuscate` is kept intentionally to preserve readable release stack traces
# and avoid breaking reflection-heavy Librespot / NewPipeExtractor / Rhino paths.
# Re-evaluate removing it only after a full release-variant E2E smoke test + mapping upload.
-dontobfuscate
-keepattributes SourceFile,LineNumberTable

## AndroidX Keep Annotations
-keep @androidx.annotation.Keep class * { *; }
-keepclassmembers class * {
    @androidx.annotation.Keep *;
}

## Kotlin Serialization
# Keep `Companion` object fields of serializable classes.
# This avoids serializer lookup through `getDeclaredClasses` as done for named companion objects.
-if @kotlinx.serialization.Serializable class **
-keepclasseswithmembers class <1> {
    static <1>$Companion Companion;
}

# Keep generated `$$serializer` classes for R8 full mode generic/polymorphic lookup.
-keepclassmembers class **$$serializer {
    *;
}
-keepnames class kotlinx.serialization.internal.PluginGeneratedSerialDescriptor
-dontnote kotlinx.serialization.AnnotationsKt

# Keep `serializer()` on companion objects (both default and named) of serializable classes.
-if @kotlinx.serialization.Serializable class ** {
    static **$* *;
}
-keepclasseswithmembers class <2>$<3> {
    kotlinx.serialization.KSerializer serializer(...);
}

# Keep `INSTANCE.serializer()` of serializable objects.
-if @kotlinx.serialization.Serializable class ** {
    public static ** INSTANCE;
}
-keepclasseswithmembers class <1> {
    public static <1> INSTANCE;
    kotlinx.serialization.KSerializer serializer(...);
}

# @Serializable and @Polymorphic are used at runtime for polymorphic serialization.
-keepattributes RuntimeVisibleAnnotations,AnnotationDefault

## Markwon — optional GIF support (android-gif-drawable) not bundled
-dontwarn pl.droidsonroids.gif.**

-dontwarn javax.servlet.ServletContainerInitializer
-dontwarn org.conscrypt.Conscrypt$Version
-dontwarn org.conscrypt.Conscrypt
-dontwarn org.conscrypt.ConscryptHostnameVerifier
-dontwarn org.openjsse.javax.net.ssl.SSLParameters
-dontwarn org.openjsse.javax.net.ssl.SSLSocket
-dontwarn org.openjsse.net.ssl.OpenJSSE
-dontwarn org.slf4j.impl.StaticLoggerBinder

## Rules for NewPipeExtractor
-keep class org.schabi.newpipe.extractor.services.youtube.protos.** { *; }
-keep class org.schabi.newpipe.extractor.timeago.patterns.** { *; }
-keep class org.schabi.newpipe.extractor.** { *; }
-keepclassmembers class org.schabi.newpipe.extractor.** { *; }
-keep class org.mozilla.javascript.** { *; }
-keep class org.mozilla.javascript.engine.** { *; }
-keep class org.mozilla.classfile.ClassFileWriter
-dontwarn org.mozilla.javascript.JavaToJSONConverters
-dontwarn org.mozilla.javascript.tools.**
-keep class javax.script.** { *; }
-dontwarn javax.script.**
-keep class jdk.dynalink.** { *; }
-dontwarn jdk.dynalink.**

## Essential for reflection/deserialization
-keepattributes Signature
-keepattributes *Annotation*
-keepattributes EnclosingMethod
-keepattributes InnerClasses

## Logging (does not affect Timber)
-assumenosideeffects class android.util.Log {
    public static boolean isLoggable(java.lang.String, int);
    public static int v(...);
    public static int d(...);
    ## Leave in release builds
    #public static int i(...);
    #public static int w(...);
    #public static int e(...);
}

# Generated automatically by the Android Gradle plugin.
-dontwarn java.beans.BeanDescriptor
-dontwarn java.beans.BeanInfo
-dontwarn java.beans.IntrospectionException
-dontwarn java.beans.Introspector
-dontwarn java.beans.PropertyDescriptor
-dontwarn java.lang.management.**

# Keep all classes within the kuromoji package
-keep class com.atilika.kuromoji.** { *; }

## Queue Persistence Rules
# Keep queue-related classes to prevent serialization issues in release builds
-keep class moe.rukamori.archivetune.models.PersistQueue { *; }
-keep class moe.rukamori.archivetune.models.PersistPlayerState { *; }
-keep class moe.rukamori.archivetune.models.QueueData { *; }
-keep class moe.rukamori.archivetune.models.QueueType { *; }
-keep class moe.rukamori.archivetune.playback.queues.** { *; }

# Keep serialization methods for queue persistence
-keepclassmembers class * implements java.io.Serializable {
    private void writeObject(java.io.ObjectOutputStream);
    private void readObject(java.io.ObjectInputStream);
}

## Media3 Protection Rules
# Protect Guava from conflicts with system versions
-keep class com.google.common.** { *; }
-keep class com.google.common.util.concurrent.** { *; }
-keep class com.google.common.collect.** { *; }
-dontwarn com.google.common.**

# Protect Media3 from obfuscation
-keep class androidx.media3.** { *; }
-keep interface androidx.media3.** { *; }
-dontwarn androidx.media3.**

## JAudioTagger - suppress missing AWT/ImageIO classes (not available on Android)
-dontwarn java.awt.**
-dontwarn javax.imageio.**
-dontwarn javax.swing.**
-keep class org.jaudiotagger.** { *; }

## Jetpack Glance
# Keep ActionCallback implementations and their no-arg constructors
-keep class * implements androidx.glance.appwidget.action.ActionCallback {
    public <init>();
}
-keep class * implements androidx.glance.action.ActionCallback {
    public <init>();
}
# Keep GlanceAppWidget and its receiver
-keep class * extends androidx.glance.appwidget.GlanceAppWidget { *; }
-keep class * extends androidx.glance.appwidget.GlanceAppWidgetReceiver { *; }

# internal Ktor HTTP Client
-keep class io.ktor.** { *; }
-dontwarn io.ktor.**

# engine HTTP Android/OkHttp Ktor
-dontwarn kotlinx.coroutines.**

## Spotify & Librespot Protection Rules (Critical for Release / Beta builds)
-keep class xyz.gianlu.librespot.** { *; }
-keep interface xyz.gianlu.librespot.** { *; }
-keepclassmembers class xyz.gianlu.librespot.** { *; }
-dontwarn xyz.gianlu.librespot.**

-keep class com.spotify.** { *; }
-keep interface com.spotify.** { *; }
-keepclassmembers class com.spotify.** { *; }
-dontwarn com.spotify.**

-keep class moe.rukamori.archivetune.spotify.** { *; }
-keep interface moe.rukamori.archivetune.spotify.** { *; }
-keepclassmembers class moe.rukamori.archivetune.spotify.** { *; }
-dontwarn moe.rukamori.archivetune.spotify.**

## Protobuf Protection Rules (required by Librespot and Spotify protocol)
-keep class com.google.protobuf.** { *; }
-keep interface com.google.protobuf.** { *; }
-dontwarn com.google.protobuf.**

## Security & Crypto for Librespot
-keep class org.bouncycastle.** { *; }
-dontwarn org.bouncycastle.**
-keep class org.conscrypt.** { *; }
-dontwarn org.conscrypt.**
-keep class androidx.security.crypto.** { *; }
-dontwarn androidx.security.crypto.**

## Gson serialization for Librespot credentials and generic TypeToken consumers
-keep class com.google.gson.** { *; }
-keep,allowobfuscation,allowshrinking class com.google.gson.reflect.TypeToken
-keep,allowobfuscation,allowshrinking class * extends com.google.gson.reflect.TypeToken
-dontwarn com.google.gson.**

## Protobuf & Enum preservation (required for Librespot session builder and Auth types)
-keepclassmembers enum * extends com.google.protobuf.ProtocolMessageEnum {
    **[] values();
    public *;
}
-keepclassmembers enum * {
    public static **[] values();
    public static ** valueOf(java.lang.String);
}

## Netty Protection Rules (required by Librespot for HTTP/2 transport)
-keep class io.netty.** { *; }
-keep interface io.netty.** { *; }
-keepclassmembers class io.netty.** { *; }
-dontwarn io.netty.**
-dontwarn io.netty.channel.epoll.**
-dontwarn io.netty.channel.kqueue.**
-dontwarn io.netty.channel.unix.**

## ArchiveTune 16.5 Appearance Studio profiles (R8 fullMode preservation)
-keep class moe.rukamori.archivetune.ui.screens.settings.studio.** { *; }
-keepclassmembers class moe.rukamori.archivetune.ui.screens.settings.studio.** { *; }

## Room Database Protection Rules (R8 full mode)
-keep class * extends androidx.room.RoomDatabase {
    public <init>();
}
-keep @androidx.room.Entity class * { *; }
-keep @androidx.room.Dao interface * { *; }
-keep class androidx.room.RoomMasterTable { *; }
-keep class * implements androidx.sqlite.db.SupportSQLiteOpenHelper$Factory {
    public <init>();
}
-dontwarn androidx.room.paging.**

## JNA & UniFFI (archivetune_core)
-keep class com.sun.jna.** { *; }
-keep class * implements com.sun.jna.** { *; }
-keep class uniffi.** { *; }
-keep class moe.rukamori.archivetune.lyrics.LyricsAudioAlignerNative { *; }

