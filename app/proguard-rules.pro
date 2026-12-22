# Kroma R8 / ProGuard hardening rules for release builds

# Preserve source/line numbers for readable crash reports
-keepattributes SourceFile,LineNumberTable,Signature,InnerClasses,EnclosingMethod,RuntimeVisibleAnnotations,RuntimeVisibleParameterAnnotations
-renamesourcefileattribute SourceFile

# Kotlin metadata (required by Moshi Kotlin reflection fallback, coroutines, Compose)
-keep class kotlin.Metadata { *; }

# Moshi & Retrofit API contracts
-keepclassmembers class * {
    @com.squareup.moshi.Json <fields>;
    @com.squareup.moshi.FromJson <methods>;
    @com.squareup.moshi.ToJson <methods>;
}
-keep @com.squareup.moshi.JsonClass class * { *; }
-keep class com.example.data.provider.** { *; }
-keep class com.example.data.remote.** { *; }
-keepattributes *Annotation*
-keepclasseswithmembers class * {
    @retrofit2.http.* <methods>;
}
-dontwarn retrofit2.**
-dontwarn okhttp3.**
-dontwarn okio.**
-dontwarn org.conscrypt.**
-dontwarn org.bouncycastle.**
-dontwarn org.openjsse.**

# Room database, entities, and DAOs
-keep class * extends androidx.room.RoomDatabase { *; }
-keep @androidx.room.Entity class * { *; }
-keep @androidx.room.Dao interface * { *; }
-keep class com.example.core.database.** { *; }

# WorkManager workers instantiated reflectively by AndroidX WorkManager
-keep class * extends androidx.work.ListenableWorker {
    public <init>(android.content.Context, androidx.work.WorkerParameters);
}
-keep class com.example.platform.scheduling.WallpaperRotationWorker { *; }

# Manifest-registered components
-keep class com.example.MainActivity { *; }
-keep class com.example.KromaApplication { *; }
-keep class com.example.platform.livewallpaper.KromaLiveWallpaperService { *; }
-keep class com.example.platform.widget.KromaWallpaperWidgetProvider { *; }
-keep class com.example.platform.scheduling.ScheduleRestoreReceiver { *; }
-keep class com.example.platform.tile.KromaRotateTileService { *; }

# AndroidX Security / Tink optional classes
-dontwarn com.google.errorprone.annotations.**
-dontwarn javax.annotation.**
