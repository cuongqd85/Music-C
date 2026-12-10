package com.cloudpulse.music.data.remote

import com.cloudpulse.music.BuildConfig
import io.github.jan.supabase.SupabaseClient
import io.github.jan.supabase.auth.Auth
import io.github.jan.supabase.createSupabaseClient
import io.github.jan.supabase.postgrest.Postgrest
import io.github.jan.supabase.serializer.KotlinXSerializer
import io.ktor.client.engine.okhttp.OkHttp
import kotlinx.serialization.json.Json

object SupabaseClientProvider {
  const val AUTH_REDIRECT_SCHEME = "com.cloudpulse.music"
  const val AUTH_REDIRECT_HOST = "auth-callback"
  const val AUTH_REDIRECT_URL = "$AUTH_REDIRECT_SCHEME://$AUTH_REDIRECT_HOST"

  val isConfigured: Boolean
    get() = BuildConfig.SUPABASE_URL.isNotBlank() && BuildConfig.SUPABASE_PUBLISHABLE_KEY.isNotBlank()

  fun createOrNull(): SupabaseClient? {
    if (!isConfigured) return null
    return createSupabaseClient(
      supabaseUrl = BuildConfig.SUPABASE_URL,
      supabaseKey = BuildConfig.SUPABASE_PUBLISHABLE_KEY
    ) {
      httpEngine = OkHttp.create()
      // Always encode default values (e.g. 0L, false) so PostgREST batch upserts
      // never omit NOT NULL columns and accidentally send NULL for matching rows.
      defaultSerializer = KotlinXSerializer(
        Json {
          ignoreUnknownKeys = true
          encodeDefaults = true
        }
      )
      install(Auth) {
        scheme = AUTH_REDIRECT_SCHEME
        host = AUTH_REDIRECT_HOST
      }
      install(Postgrest)
    }
  }
}
