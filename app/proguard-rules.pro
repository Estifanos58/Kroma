# Kroma R8 / ProGuard hardening rules for release builds

# Preserve source/line numbers for readable crash reports
-keepattributes SourceFile,LineNumberTable,Signature,InnerClasses,EnclosingMethod,RuntimeVisibleAnnotations,RuntimeVisibleParameterAnnotations
-renamesourcefileattribute SourceFile

# Moshi & Retrofit API contracts (Moshi codegen emits exact rules for @JsonClass DTOs)
-keepclasseswithmembers class * {
    @retrofit2.http.* <methods>;
}
-dontwarn retrofit2.**
-dontwarn okhttp3.**
-dontwarn okio.**
-dontwarn org.conscrypt.**
-dontwarn org.bouncycastle.**
-dontwarn org.openjsse.**

# Room database (Room & KSP emit consumer keep rules for generated Impl/DAOs)
-keep class * extends androidx.room.RoomDatabase {
    <init>();
}

# WorkManager workers instantiated reflectively by AndroidX WorkManager
-keep class * extends androidx.work.ListenableWorker {
    public <init>(android.content.Context, androidx.work.WorkerParameters);
}

# AndroidX Security / Tink optional annotations
-dontwarn com.google.errorprone.annotations.**
-dontwarn javax.annotation.**
