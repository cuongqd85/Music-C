# ==========================================================================
# Music-C (com.cloudpulse.music) — R8 / ProGuard rules for release builds
# ==========================================================================

# Keep useful attributes for serialization, reflection and readable crash traces
-keepattributes *Annotation*, InnerClasses, Signature, EnclosingMethod, Exceptions
-keepattributes SourceFile, LineNumberTable
-renamesourcefileattribute SourceFile

# --------------------------------------------------------------------------
# Kotlinx Serialization (Backup JSON, Supabase DTOs, LRCLIB, AI & Fingerprint,
# AppUpdate + GitHub Releases DTOs, Google Drive / Multi-Host API models,
# FshareVipCredentials, SyncVaultCrypto E2E Vault & SecureTokenStore payloads)
# --------------------------------------------------------------------------
-keepclassmembers @kotlinx.serialization.Serializable class com.cloudpulse.music.** {
    *** Companion;
    *** INSTANCE;
    kotlinx.serialization.KSerializer serializer(...);
    <fields>;
}
-keep,includedescriptorclasses class com.cloudpulse.music.**$$serializer { *; }
-keepclasseswithmembers class com.cloudpulse.music.** {
    kotlinx.serialization.KSerializer serializer(...);
}
-if @kotlinx.serialization.Serializable class com.cloudpulse.music.**
-keepclassmembers class <1>$Companion {
    kotlinx.serialization.KSerializer serializer(...);
}
-keep @kotlinx.serialization.Serializable class com.cloudpulse.music.** { *; }
-keep class com.cloudpulse.music.cloud.FshareVipCredentials { *; }
-keep class com.cloudpulse.music.cloud.GoogleDriveStreamHelper { *; }
-keep class com.cloudpulse.music.cloud.MegaCrypto { *; }
-keep class com.cloudpulse.music.cloud.MultiHostUriCodec { *; }
-keep class com.cloudpulse.music.sync.SyncVaultCrypto { *; }
-keep class com.cloudpulse.music.sync.SyncedSecretsBundle { *; }
-keep class com.cloudpulse.music.sync.EncryptedVaultEnvelope { *; }
-keep class com.cloudpulse.music.sync.RemoteUserSettingsDto { *; }
-keep class com.cloudpulse.music.sync.RemoteHandoffDto { *; }
-keep class com.cloudpulse.music.sync.TvPairingCrypto { *; }
-keep class com.cloudpulse.music.sync.TvDriveSessionTransfer { *; }
-keep class com.cloudpulse.music.sync.TvPairingPayload { *; }
-keep class com.cloudpulse.music.sync.TvPairingEnvelope { *; }
-keep class com.cloudpulse.music.sync.TvPairingCreateRpcRequest { *; }
-keep class com.cloudpulse.music.sync.TvPairingCreateRpcResponse { *; }
-keep class com.cloudpulse.music.sync.TvPairingApproveRpcRequest { *; }
-keep class com.cloudpulse.music.sync.TvPairingApproveRpcResponse { *; }
-keep class com.cloudpulse.music.sync.TvPairingPollRpcRequest { *; }
-keep class com.cloudpulse.music.sync.TvPairingPollRpcResponse { *; }
-keep class com.cloudpulse.music.sync.TvCastTrackPayload { *; }
-keep class com.cloudpulse.music.sync.TvCastCommandPayload { *; }
-keep class com.cloudpulse.music.sync.TvRemoteCommandDto { *; }
-keep class com.cloudpulse.music.sync.InsertTvRemoteCommandDto { *; }
-keep class com.cloudpulse.music.sync.MarkCommandStatusDto { *; }
-keep class com.cloudpulse.music.update.AppReleaseInfo { *; }
-keep class com.cloudpulse.music.update.GitHubReleaseDto { *; }
-keep class com.cloudpulse.music.update.GitHubReleaseAssetDto { *; }
-dontnote kotlinx.serialization.**

# --------------------------------------------------------------------------
# Room (entities, DAOs, generated *_Impl database)
# --------------------------------------------------------------------------
-keep class * extends androidx.room.RoomDatabase { <init>(...); }
-keep @androidx.room.Entity class com.cloudpulse.music.data.local.** { *; }
-keep @androidx.room.Dao interface com.cloudpulse.music.data.local.** { *; }
-dontwarn androidx.room.paging.**

# --------------------------------------------------------------------------
# AndroidX Media3 (ExoPlayer, MediaSession / MediaLibraryService, OkHttp DataSource)
# --------------------------------------------------------------------------
-keep class androidx.media3.session.** { *; }
-keep class com.cloudpulse.music.playback.MusicPlaybackService { *; }
-keep class com.cloudpulse.music.playback.MusicLibraryCallback { *; }
-keep class io.github.anilbeesetti.nextlib.media3ext.** { *; }
-dontwarn io.github.anilbeesetti.nextlib.media3ext.**
-dontwarn androidx.media3.**

# WorkManager workers are instantiated reflectively by class name
-keep class * extends androidx.work.ListenableWorker {
    <init>(android.content.Context, androidx.work.WorkerParameters);
}

# Home Screen widget
-keep class com.cloudpulse.music.widget.** { *; }

# --------------------------------------------------------------------------
# OkHttp / Okio
# --------------------------------------------------------------------------
-dontwarn okhttp3.internal.platform.**
-dontwarn org.conscrypt.**
-dontwarn org.bouncycastle.**
-dontwarn org.openjsse.**
-dontwarn okio.**

# --------------------------------------------------------------------------
# Ktor client (used by Supabase Kotlin SDK) & Supabase
# --------------------------------------------------------------------------
-keep class io.ktor.client.engine.okhttp.** { *; }
-keep class io.ktor.serialization.kotlinx.** { *; }
-dontwarn io.ktor.**
-dontwarn java.lang.management.**
-dontwarn org.slf4j.**
-keep class io.github.jan.supabase.** { *; }
-dontwarn io.github.jan.supabase.**

# Coroutines
-keepnames class kotlinx.coroutines.internal.MainDispatcherFactory {}
-keepnames class kotlinx.coroutines.CoroutineExceptionHandler {}
-dontwarn kotlinx.coroutines.debug.**

# Coil
-dontwarn coil.**

# Google Play Services Auth (Native Google Drive AuthorizationClient)
-dontwarn com.google.android.gms.**

# Guava (pulled in by Media3) & ZXing QR generator
-dontwarn com.google.common.**
-dontwarn com.google.errorprone.annotations.**
-dontwarn javax.annotation.**
-dontwarn org.checkerframework.**
-dontwarn com.google.zxing.**

# --------------------------------------------------------------------------
# NewPipeExtractor (YouTube audio stream, playlist & timed captions extractor)
# --------------------------------------------------------------------------
-keep class org.schabi.newpipe.extractor.** { *; }
-keep class org.mozilla.javascript.** { *; }
-keep class org.mozilla.classfile.ClassFileWriter
-dontwarn org.mozilla.javascript.**
-dontwarn org.schabi.newpipe.extractor.**
-dontwarn org.jsoup.**
-dontwarn com.grack.nanojson.**
