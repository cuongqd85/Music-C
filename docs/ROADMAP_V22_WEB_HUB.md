# Music-C v2.2 Roadmap — Web/Desktop Hub + Sync Phone & Android TV

> **Kiến trúc mục tiêu**: Biến **Music-C Web/Desktop Studio (PWA)** thành trung tâm nghe nhạc, quản lý/gom Album và biên tập Lyric trên PC; đồng bộ sạch sẽ & khóa cứng xuống **Điện thoại** và **Android TV** qua Supabase.
>
> **Trạng thái nền tảng**: `v2.1.2` (`versionCode = 42`), GitHub repo `cuongqd85/Music-C`, bảng `public.track_lyrics` (RLS) đã kích hoạt trên Supabase `ukyqmabaqqlbumqevofg`.
>
> **Quy tắc tiết kiệm Quota (Gói Pro)**:
> - Mỗi Batch chạy trong **1 New Conversation riêng** (tránh mang lịch sử cũ).
> - Đọc thẳng các file mục tiêu, không quét toàn bộ repo.
> - Gộp edit, chỉ chạy `./gradlew.bat testDebugUnitTest assembleRelease --no-daemon` **1 lần cuối** ở các Batch có sửa Android.
> - Sau khi hoàn thành mỗi Batch, đánh dấu `[x]` vào file này và ghi rõ phiên bản / file đã tạo để Batch sau nối tiếp ngay.

---

## Batch 1 — Chuẩn hóa Đồng bộ Phone ↔ TV & Chỉ mục Tracks (`v2.2.0`, `versionCode = 43`)
- **Trạng thái**: `[x] Hoàn thành (v2.2.0, versionCode = 43)`
- **Model khuyến nghị**: `Medium` (hoặc `High` nếu cần phân tích sâu conflict Sync)
- **File trọng tâm**:
  - `app/src/main/kotlin/com/cloudpulse/music/sync/CloudSyncManager.kt`
  - `app/src/main/kotlin/com/cloudpulse/music/sync/SyncConflictResolver.kt`, `CloudSyncWorker.kt`
  - `app/src/main/kotlin/com/cloudpulse/music/data/local/Daos.kt`, `app/src/main/kotlin/com/cloudpulse/music/data/repository/LibraryRepository.kt`
  - `app/src/main/kotlin/com/cloudpulse/music/ui/settings/CloudSyncSettingsCard.kt`, `CloudPulseApp.kt`, `TvSettingsScreen.kt`, `MusicCTvApp.kt`
  - `app/src/test/kotlin/com/cloudpulse/music/sync/SyncConflictResolverTest.kt`
- **Nhiệm vụ chi tiết**:
  - [x] **Cascade-delete khi kéo `saved_sources` đã xóa**: Trong `CloudSyncManager.pullSavedSources()`, khi nhận `deleted_at != null`, xóa cascade toàn bộ `tracks` local thuộc `savedSourceId` đó trong Room DB (tránh album đã xóa ở ĐT vẫn còn trên TV).
  - [x] **Soft-delete nhất quán khi xóa ở local**: Mọi thao tác xóa nguồn/album trên Phone hoặc TV đều cập nhật `deletedAtEpochMs` + `PENDING_DELETE` cho `saved_sources` liên quan (kèm bản trùng `remoteId`) và đẩy ngầm lên Supabase ngay.
  - [x] **Chuẩn hóa sync nguồn Google Drive cá nhân**: Không lệ thuộc cứng vào UUID `cloudAccountId` cục bộ giữa 2 máy (map theo `provider` + tài khoản Google Drive đang đăng nhập trên máy đích; canonical source/track ID độc lập với UUID account cục bộ).
  - [x] **Auto-scan nguồn mới kéo về**: Khi `pullSavedSources()` thêm nguồn mới trên máy khác, đặt `lastScannedAtEpochMs = null` cho trạng thái local (không copy mù `lastScannedAt` của máy cũ), và tự động kích hoạt quét ngầm (`auto-scan`) các `unscannedSources` ngay sau khi Sync xong trên Phone, TV và `CloudSyncWorker`.
  - [x] **Nút "Đồng bộ & Dọn sạch thư viện (Reconcile)"**: Trong Cài đặt Cloud Sync (Phone & TV), đối chiếu toàn bộ `saved_sources` active trên Supabase và dọn sạch các `tracks`/album mồ côi & nguồn trùng còn sót từ phiên bản cũ.
  - [x] **Đồng bộ chỉ mục `tracks` gọn nhẹ cho Web Hub**: Tự động đẩy metadata bài hát (`title`, `artist`, `album`, `duration_ms`, `provider`, `remote_file_id`, `saved_source_id`, ...) theo batch 80 lên bảng `tracks` trên Supabase ngay cả ở chế độ Nhẹ và đẩy toàn bộ catalog khi Reconcile để Web/Desktop Studio hiển thị & phát nhạc trực tiếp.
- **Tiêu chí hoàn thành (DoD)**:
  - Unit tests pass (`testDebugUnitTest`), build `assembleRelease` thành công (`v2.2.0`, `versionCode = 43`).
  - Publish GitHub Release `v2.2.0` sẵn sàng cài OTA/ADB lên Điện thoại & TV.

---

## Batch 2 — Music-C Web/Desktop PWA: Nghe nhạc + Quản lý & Gom Album nhỏ (`docs/studio.html`)
- **Trạng thái**: `[x] Hoàn thành (GitHub Pages: docs/studio.html)`
- **Model khuyến nghị**: `Medium`
- **File trọng tâm**:
  - `docs/companion.html` (đã thêm nút mở nhanh `Music-C Studio`)
  - `docs/studio.html`, `docs/studio.css`, `docs/studio.js`, `docs/manifest.json`, `docs/sw.js` (PWA installable trên Windows/Mac)
- **Nhiệm vụ chi tiết**:
  - [x] **PWA cài được như App Desktop**: `manifest.json` + `sw.js` + icon `docs/ic_cloudpulse_512.png` + nút `Cài App lên PC` (`beforeinstallprompt`).
  - [x] **Xác thực dùng chung**: Tái sử dụng Supabase Auth (`music_c_companion_session_v1`) + kết nối Google Drive OAuth trên Web (GIS Token Client + fallback dán Access Token).
  - [x] **Giao diện Web Music Player trên PC**:
    - Sidebar: *Thư viện Album*, *Quản lý & Gom Album*, *Lyrics Studio* (placeholder nối Batch 3), *Cài đặt & Đồng bộ*.
    - Vùng chính: lưới Album, tìm kiếm nhanh, danh sách bài hát trong Album (hỗ trợ live-scan Drive nếu chưa có chỉ mục).
    - Thanh Player cố định ở đáy: Play/Pause, Next/Prev, Shuffle/Repeat, thanh tua, âm lượng, hiển thị tên bài/ca sĩ/định dạng; **phát trực tiếp từ Google Drive cá nhân** (fetch stream bằng Bearer token vào HTML5 `<audio>` hỗ trợ MP3/FLAC/WAV/M4A/OGG).
  - [x] **Tính năng Gom nhiều Album nhỏ (1–2 bài) thành 1 Album lớn**:
    - Bộ lọc nhanh *"Album ít bài (≤ 2 bài)"* (tùy chỉnh ngưỡng 1–5 bài) + checkbox chọn nhiều album.
    - Modal *"Gom vào 1 Album lớn"*: chọn 1 folder/album đích có sẵn hoặc tạo folder Album lớn mới trên Google Drive cá nhân.
    - Dùng Google Drive API (`files.update` với `addParents` + `removeParents`) di chuyển tức thì các file nhạc từ các folder con vào folder đích (không tải lên/xuống lại, tự xử lý trùng tên file), hiển thị thanh tiến độ % tổng & log trực tiếp.
    - Sau khi chuyển thành công 100% file của folder con: đưa folder con đã rỗng vào Thùng rác Drive (`trashed: true`), đánh dấu `deleted_at` cho các `saved_sources` con cũ và upsert 1 `saved_sources` Album lớn duy nhất + cập nhật `tracks` trên Supabase để Phone & TV tự đồng bộ sạch sẽ.
    - Nguồn chỉ đọc (link share không có quyền ghi): cảnh báo rõ và gợi ý chép về Drive cá nhân trước khi gom.
- **Tiêu chí hoàn thành (DoD)**:
  - Không sửa code Android ở Batch này.
  - Kiểm tra syntax JS/HTML/JSON sạch sẽ, push lên GitHub Pages (`docs/`).

---

## Batch 3 — Tích hợp Lyrics Studio chuyên sâu vào Web/Desktop Player
- **Trạng thái**: `[x] Hoàn thành (kèm thiết kế lại toàn diện Responsive Desktop + Mobile cho docs/studio.html)`
- **Model khuyến nghị**: `Medium`
- **File trọng tâm**:
  - `LyricsSyncCodec.kt` (đã đối chiếu khớp 100% thuật toán `track_fingerprint`)
  - `docs/studio.html`, `docs/studio.js`, `docs/studio.css`, `docs/sw.js`
- **Nhiệm vụ chi tiết**:
  - [x] **Danh sách bài hát cần làm Lyric**: Bộ lọc *"Tất cả"*, *"Chưa có"*, *"Lời thường"*, *"Có LRC"*, *"Đã khóa Studio"* (`studio_locked`); tìm theo tên bài/ca sĩ/album.
  - [x] **Tìm kiếm nâng cao LRCLIB**: Tìm theo Tên bài + Ca sĩ + Album + Thời lượng, hiện danh sách kết quả kèm độ lệch thời lượng (giây), xem trước nội dung LRC và nạp vào khung biên tập bằng 1 click.
  - [x] **Biên tập & Tap-Sync trực tiếp theo Web Player đang phát**:
    - Karaoke Preview chạy highlight thời gian thực theo vị trí `<audio>` (click vào bất kỳ dòng nào để tua nhạc đến đúng giây đó kiểm tra).
    - Chế độ **Tap-Sync bằng bàn phím**: dán lời thường, nghe nhạc đang phát và nhấn phím `Space` để chấm mốc `[mm:ss.xx]` cho từng dòng; phím mũi tên `←`/`→` tua lùi/tới `±3s`; nút dịch toàn bộ offset (`±100ms`, `±500ms`, `±1s`); sửa chính tả trực tiếp.
  - [x] **Lưu & Đồng bộ cứng lên App**: Upsert vào bảng `public.track_lyrics` trên Supabase (`on_conflict=user_id,track_fingerprint`) với `source = 'studio_locked'`, khớp chính xác `track_fingerprint` của app Android.
- **Tiêu chí hoàn thành (DoD)**:
  - Thuật toán `track_fingerprint` trong JS khớp 100% với `LyricsSyncCodec.kt` (đã kiểm chứng bằng Node assert test).
  - Giao diện responsive sạch đẹp cho cả Desktop (`>= 900px`) và Mobile (`< 900px`: Bottom Nav + Mini-Player + Full-Screen Now Playing Sheet + 100% SVG icons), push lên GitHub Pages (`docs/`).

---

## Batch 4 — Đồng bộ cứng Lyric (`studio_locked`) trên Phone & Android TV (`v2.2.1`, `versionCode = 44`)
- **Trạng thái**: `[x] Hoàn thành (v2.2.1, versionCode = 44)`
- **Model khuyến nghị**: `Medium`
- **File trọng tâm**:
  - `LyricsSourceMeta.kt`, `LyricsSyncCodec.kt`, `LyricsRepository.kt`, `CloudSyncManager.kt`
  - `LyricsPanel.kt` (Phone) & `TvPlayerScreen.kt` + `MusicCTvApp.kt` (Android TV)
  - `LyricsSyncCodecTest.kt`
- **Nhiệm vụ chi tiết**:
  - [x] **Ưu tiên tuyệt đối `studio_locked`**: Khi pull `public.track_lyrics`, mọi bản có `source = 'studio_locked'` (`RANK_STUDIO_LOCKED = 1000`) tự động ghi đè bản lyric local cũ (trừ khi local cũng là `studio_locked` mới hơn) và khóa cứng không cho auto-fetch/LRCLIB ghi đè lại.
  - [x] **Khớp linh hoạt**: Ưu tiên khớp theo `track_fingerprint`, fallback theo `provider + remote_file_id` (và `track_id`).
  - [x] **UI nhận diện**: Hiển thị huy hiệu `🔒 Studio` trên màn hình Lyrics của Điện thoại & Android TV; vẫn cho phép người dùng chủ động đổi/tìm lại hoặc sửa tay nếu muốn.
- **Tiêu chí hoàn thành (DoD)**:
  - Unit tests pass (bao gồm test ưu tiên `studio_locked`), build `assembleRelease` thành công (`v2.2.1`, `versionCode = 44`).
  - Publish GitHub Release `v2.2.1` (cài được qua OTA trên Điện thoại & TV).
