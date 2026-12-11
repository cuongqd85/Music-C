package com.cloudpulse.music.sync

import com.cloudpulse.music.data.local.TrackEntity
import io.github.jan.supabase.SupabaseClient
import io.github.jan.supabase.auth.auth
import io.github.jan.supabase.postgrest.from
import io.github.jan.supabase.postgrest.query.Order
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

@Serializable
private data class InsertTvRemoteCommandDto(
  @SerialName("user_id") val userId: String,
  @SerialName("command_type") val commandType: String,
  val payload: TvCastCommandPayload,
  val status: String = "pending"
)

@Serializable
private data class MarkCommandStatusDto(
  val status: String,
  @SerialName("executed_at") val executedAt: String
)

/**
 * Coordinates instant Phone -> Android TV playback casting & remote control over Supabase
 * (`public.tv_remote_commands`, strictly isolated per `auth.uid()` via RLS).
 */
class TvRemoteCastManager(
  private val supabaseClient: SupabaseClient?
) {
  val isConfigured: Boolean
    get() = supabaseClient != null

  /**
   * Called on Phone: pushes the active song + surrounding Album/Queue + exact playback position
   * to the user's Android TV.
   */
  suspend fun pushPlaybackToTv(
    tracks: List<TrackEntity>,
    currentIndex: Int,
    positionMs: Long,
    senderName: String = "Điện thoại"
  ): Result<String> = withContext(Dispatchers.IO) {
    runCatching {
      val client = supabaseClient
        ?: throw IllegalStateException("Chưa cấu hình Supabase.")
      val userId = client.auth.currentUserOrNull()?.id
        ?: throw IllegalStateException("Hãy đăng nhập Đồng bộ Đám mây (Cài đặt → Đồng bộ) để đẩy nhạc lên Android TV.")

      val payload = TvRemoteCastCodec.buildPlayQueuePayload(
        tracks = tracks,
        currentIndex = currentIndex,
        positionMs = positionMs,
        senderName = senderName
      ).getOrThrow()

      val nowIso = SyncConflictResolver.epochMsToIso(System.currentTimeMillis())
      // Expire any stale unconsumed commands first so TV strictly executes this latest push
      runCatching {
        client.from("tv_remote_commands").update(
          MarkCommandStatusDto(status = "expired", executedAt = nowIso)
        ) {
          filter {
            eq("user_id", userId)
            eq("status", "pending")
          }
        }
      }

      client.from("tv_remote_commands").insert(
        InsertTvRemoteCommandDto(
          userId = userId,
          commandType = TvRemoteCommandType.PLAY_TRACK.dbValue,
          payload = payload,
          status = "pending"
        )
      )
      payload.tracks[payload.startIndex].title
    }
  }

  /**
   * Called on Phone: sends a lightweight playback remote control action (`play_pause`, `next`, `previous`, `seek_by`)
   * to the user's Android TV.
   */
  suspend fun sendRemoteControl(
    commandType: TvRemoteCommandType,
    seekDeltaMs: Long = 0L
  ): Result<Unit> = withContext(Dispatchers.IO) {
    runCatching {
      val client = supabaseClient
        ?: throw IllegalStateException("Chưa cấu hình Supabase.")
      val userId = client.auth.currentUserOrNull()?.id
        ?: throw IllegalStateException("Chưa đăng nhập tài khoản đồng bộ.")

      client.from("tv_remote_commands").insert(
        InsertTvRemoteCommandDto(
          userId = userId,
          commandType = commandType.dbValue,
          payload = TvCastCommandPayload(seekDeltaMs = seekDeltaMs),
          status = "pending"
        )
      )
      Unit
    }
  }

  /**
   * Called on Android TV every ~2s while signed in: fetches the newest fresh `pending` command
   * and immediately marks it `executed` (or `expired` if stale > 2 minutes) so it never replays.
   */
  suspend fun pollAndConsumeLatestPendingCommand(): TvRemoteCommandDto? = withContext(Dispatchers.IO) {
    val client = supabaseClient ?: return@withContext null
    val userId = client.auth.currentUserOrNull()?.id ?: return@withContext null

    runCatching {
      val pending = client.from("tv_remote_commands").select {
        filter {
          eq("user_id", userId)
          eq("status", "pending")
        }
        order(column = "created_at", order = Order.DESCENDING)
        limit(3)
      }.decodeList<TvRemoteCommandDto>()

      if (pending.isEmpty()) return@runCatching null

      val nowMs = System.currentTimeMillis()
      val nowIso = SyncConflictResolver.epochMsToIso(nowMs)
      val newest = pending.first()
      val createdMs = SyncConflictResolver.isoToEpochMs(newest.createdAt)
      val isFresh = TvRemoteCastCodec.isCommandFresh(createdMs, nowMs)

      // Mark all fetched pending rows consumed/expired so older commands never queue up
      for ((idx, cmd) in pending.withIndex()) {
        val nextStatus = if (idx == 0 && isFresh) "executed" else "expired"
        runCatching {
          client.from("tv_remote_commands").update(
            MarkCommandStatusDto(status = nextStatus, executedAt = nowIso)
          ) {
            filter { eq("id", cmd.id) }
          }
        }
      }

      if (isFresh) newest else null
    }.getOrNull()
  }

  companion object {
    const val TV_POLL_INTERVAL_MS = 4_000L
  }
}
