# Music-C v2.5 Roadmap — Audiophile DSP, Embedded CUE & Web Studio PEQ

> **Kiến trúc mục tiêu**: Hoàn thiện hệ sinh thái Audiophile đồng nhất **Phone ↔ Android TV ↔ Web Studio (PC)** — chung hồ sơ Parametric EQ/AutoEq, hỗ trợ BS2B Crossfeed & Channel Balance 64-bit, đọc trực tiếp Embedded CUE trong file `.flac`, và cập nhật tài liệu/trang chủ xứng tầm bản phát hành mới.
>
> **Trạng thái nền tảng**: `v2.4.0` (`versionCode = 48`), commit `79d5abd` trên `cuongqd85/Music-C`, GitHub Pages `https://cuongqd85.github.io/Music-C/studio.html` (SW `v2.4.0-r15`), Room DB `v4`, 212/212 unit tests pass.
>
> **Quy tắc tiết kiệm Quota (Gói Pro)**:
> - Mỗi Batch chạy trong **1 New Conversation riêng** (tránh mang lịch sử cũ).
> - Đọc thẳng các file mục tiêu liệt kê bên dưới, không quét toàn bộ repo.
> - Gộp chỉnh sửa, chỉ chạy `./gradlew.bat :app:testDebugUnitTest` (và `:app:assembleRelease` khi phát hành) **1 lần cuối** ở Batch có sửa Android.
> - Sau khi xong mỗi Batch, đánh dấu `[x]` vào file này kèm commit/version để Batch sau nối tiếp ngay.

---

## Batch 0 — Kiểm thử thực chiến `v2.4.0` & Cập nhật Tài liệu/Trang chủ (`v2.4.1` nếu có lỗi)
- **Trạng thái**: `[~] Đã hoàn tất cập nhật Tài liệu/Trang chủ (đang chờ người dùng test thực tế trên máy thật)`
- **File trọng tâm**:
  - `README.md`, `docs/index.html`, `docs/HUONG_DAN_SU_DUNG.md`
  - (Chỉ sửa code Android/JS nếu phát hiện lỗi khi test thực tế trên máy thật)
- **Checklist kiểm thử trên máy thật (Phone + Android TV + PC)**:
  - [ ] Cập nhật OTA từ bản cũ lên `v2.4.0` (Build 48) và kiểm tra dữ liệu Room Migration `v3 → v4` giữ nguyên 100%.
  - [ ] Test **PEQ & AutoEq**: Chọn 1 tai nghe trong **Kho 11 hồ sơ AutoEq**, chỉnh tay 1 band (`Fc`, `Gain`, `Q`), **Xuất `.txt`**, và đồng bộ kiểm tra nhãn PEQ trên Android TV.
  - [ ] Test **CUE Sheet (Android)**: Quét 1 thư mục có `.cue` + `.flac`/`.wav`/`.ape` (Local & Google Drive), phát/tua/tự chuyển bài, khớp `.lrc` từng track, và tải Offline album CUE (xác nhận chỉ tải 1 file đĩa gốc dùng chung).
  - [ ] Test **CUE Sheet (Web Studio)**: Mở `https://cuongqd85.github.io/Music-C/studio.html`, quét folder Google Drive có `.cue`, chuyển bài cùng đĩa không tải lại stream, kiểm tra Karaoke Preview & Tap-Sync.
- **Nhiệm vụ cập nhật tài liệu**:
  - [x] Cập nhật `README.md`, `docs/index.html`, `docs/HUONG_DAN_SU_DUNG.md` bổ sung mục **Music-C Web Studio PWA (`studio.html`)**, **Android TV**, **Parametric EQ 64-bit + AutoEq Catalog/Export**, và **CUE Sheet Lossless**.
  - [x] Đồng bộ `docs/` + `README.md` lên `main` (GitHub Pages tự cập nhật sau ~30 giây).

---

## Batch 1 — Android Audiophile DSP nâng cao & Embedded FLAC `CUESHEET` (`v2.5.0`, `versionCode = 49`)
- **Trạng thái**: `[x] Hoàn thành (219/219 unit tests pass, 0 Kotlin warnings — sẵn sàng sang Batch 2 & Release v2.5.0)`
- **File trọng tâm**:
  - DSP: `app/src/main/kotlin/com/cloudpulse/music/audio/HiFiSoftwareEqAudioProcessor.kt`, `ReplayGain.kt`, `AudioEqModels.kt`, `AudioEqController.kt`, `AudioSignalPathFormatter.kt`, `PlaybackPreferences.kt`
  - UI & Sync: `app/src/main/kotlin/com/cloudpulse/music/ui/eq/EqualizerScreen.kt`, `app/src/main/kotlin/com/cloudpulse/music/sync/CloudSyncManager.kt`, `AppContainer.kt`, `TvSettingsScreen.kt`
  - Embedded CUE: `app/src/main/kotlin/com/cloudpulse/music/domain/cue/FlacEmbeddedCueReader.kt` (mới), `LibraryRepository.kt`, `GoogleDriveProvider.kt`, `MultiHostCloudProvider.kt`
  - Unit Tests: `HiFiDspCoreTest.kt`, `AudioSignalPathFormatterTest.kt`, `FlacEmbeddedCueReaderTest.kt` (mới)
- **Nhiệm vụ chi tiết**:
  - [x] **BS2B Headphone Crossfeed (64-bit DSP)**: Tích hợp 3 mức cài đặt sẵn chuẩn Bauer Stereophonic-to-Binaural (`Jan Meier 650 Hz · 9.5 dB` / `CMoy 700 Hz · 6.0 dB` / `BS2B Default 700 Hz · 4.5 dB`) trực tiếp trong `HiFiDspCore` (xử lý 64-bit stereo bảo toàn 100% bass mono `L == R`, 0 phân bổ bộ nhớ trong vòng lặp audio).
  - [x] **Channel Balance (L/R) & Mono/Stereo Toggle**: Chỉnh cân bằng trái/phải (`-1.0` đến `+1.0`) và chế độ Mono downmix an toàn trong `HiFiDspCore` (áp dụng trước Balance); cập nhật `AudioSignalPathFormatter` hiển thị badge `Mono` / `BS2B` / `Balance` trên đường dẫn tín hiệu Hi-Res.
  - [x] **PEQ Auto-Preamp thông minh (Anti-Clipping)**: `HiFiDspCore.recommendPeqPreampDb(...)` + nút 1 chạm **Auto Preamp** trên `EqualizerScreen` tự tính Preamp âm theo đỉnh đáp tuyến tổng hợp 20 Hz – 20 kHz + `0.5 dB` headroom chống vỡ tiếng.
  - [x] **Đồng bộ cài đặt DSP mới**: Lưu & đồng bộ `audiophile` (`replayGainMode`, `preampWithoutRgDb`, `preventClipping`, `balance`, `monoDownmix`, `crossfeedEnabled`, `crossfeedLevel`) trong `user_settings.eq_settings` JSONB (không sửa schema Supabase hay Room DB) và hiển thị tóm tắt DSP đồng bộ trên Android TV.
  - [x] **Đọc Embedded `CUESHEET` trong file `.flac`**:
    - Viết pure-Kotlin `FlacEmbeddedCueReader` phân tích metadata block `VORBIS_COMMENT` (`CUESHEET=...`), `CUESHEET` binary (block type 5) và `STREAMINFO` (block type 0), bỏ qua ID3v2 đầu file và block `PICTURE` cỡ lớn khi đọc file local; thêm HTTP `Range` header vào `GoogleDriveProvider` & `MultiHostCloudProvider` để peek nhẹ header file `.flac` nguyên đĩa trên Cloud.
    - Tích hợp tự động vào `LibraryRepository` (Local & Cloud) khi thư mục không có file `.cue` rời.
  - [x] **Unit Test bắt buộc**: Test đáp ứng suy hao dB chuẩn BS2B, Mono Downmix + Balance, Auto-Preamp chống clipping, và `FlacEmbeddedCueReader` (Vorbis `CUESHEET` tiếng Việt, binary block type 5, ID3 + 300 KB PICTURE skip).
- **Tiêu chí hoàn thành (DoD)**:
  - `$env:JAVA_HOME = 'C:\Program Files\Android\Android Studio\jbr'; .\gradlew.bat :app:testDebugUnitTest` → `BUILD SUCCESSFUL` (0 errors, 0 Kotlin warnings).

---

## Batch 2 — Web Studio (`docs/studio.html`): Parametric EQ trên PC & Quản lý CUE
- **Trạng thái**: `[x] Hoàn thành (SW v2.5.0-r16, node --check + WEB_STUDIO_CUE_TESTS_PASSED + WEB_STUDIO_BATCH2_TESTS_PASSED)`
- **File trọng tâm**:
  - `docs/studio.html`, `docs/studio.js`, `docs/studio.css`, `docs/sw.js`
  - `app/src/main/kotlin/com/cloudpulse/music/audio/BuiltInAutoEqCatalog.kt` & `AutoEqParser.kt` (đối chiếu đồng bộ 11 hồ sơ tai nghe & schema JSON `PeqCodec`)
- **Nhiệm vụ chi tiết**:
  - [x] **Web Audio API Parametric EQ Engine (`AudioContext` + `GainNode` Preamp + chuỗi 10 `BiquadFilterNode` + Limiter `-0.5 dB`)**:
    - Nối trực tiếp vào `<audio>` của Web Studio (bật/tắt Bypass tức thì, tự resume khi nhấn Play, không gián đoạn phát nhạc).
    - Hỗ trợ đầy đủ 10 band `PK` (`peaking`), `LS` (`lowshelf`), `HS` (`highshelf`) + Preamp dB + nút **Auto Preamp** chống clipping + đồ thị đáp tuyến SVG trực quan 20 Hz – 20 kHz.
  - [x] **Đồng bộ 2 chiều Preset PEQ với Phone & Android TV qua Supabase**:
    - Đọc/ghi trực tiếp `eq_presets` + `user_settings.eq_settings.peqPresetsMap` khớp 100% cấu trúc `PeqCodec` và `CloudSyncManager.kt` (tự re-fetch & merge giữ nguyên `routeProfilesJson`, `last_handoff`, E2E vault).
    - Tích hợp sẵn bộ **11 hồ sơ AutoEq (Harman Target)** có tìm kiếm/lọc theo dòng tai nghe + nút **Nhập AutoEq (`.txt` / dán text)** và **Xuất file `.txt` Equalizer APO** ngay trên Web Studio.
  - [x] **Quản lý & Xuất file `.cue` trong Web Studio**:
    - Modal **Quản lý / Xuất .cue** trong chi tiết album CUE: xem bảng mốc `INDEX 01 mm:ss:ff`, chỉnh nhanh tên Album / Ca sĩ / tên từng bài hát, áp dụng tức thì hoặc tải file `.cue` chuẩn UTF-8.
  - [x] Bump cache Service Worker (`music-c-studio-v2.5.0-r16` trong `docs/sw.js` & `docs/studio.html`) và kiểm chứng `node --check` + Node unit test cho PEQ/AutoEq & CUE exporter JS.
- **Tiêu chí hoàn thành (DoD)**:
  - Không sửa code Android ở Batch này.
  - `node --check docs/studio.js` & `node --check docs/sw.js` sạch, Node test cho PEQ/AutoEq JS pass 100%.

---

## Batch 3 — Build, Đóng gói & Phát hành chính thức `v2.5.0` (`versionCode = 49`)
- **Trạng thái**: `[x] Hoàn thành (v2.5.0, versionCode = 49, APK 29.35 MB, 219/219 unit tests pass)`
- **Nhiệm vụ chi tiết**:
  - [x] Bump `versionCode = 49`, `versionName = "2.5.0"` trong `app/build.gradle.kts`.
  - [x] Chạy `:app:testDebugUnitTest` và `:app:assembleRelease` xác nhận `BUILD SUCCESSFUL`.
  - [x] Đóng gói `dist/Music-C-v2.5.0.apk`, tính SHA-256 (`a5b4f43a22db1cb99a998a347f46eeb41e882f87a93da6f602cda0c01d21874b`), tạo `dist/release-notes-v2.5.0.md` chuẩn OTA.
  - [x] Đồng bộ mã nguồn sạch + `docs/` lên `main` và phát hành GitHub Release `v2.5.0` kèm file APK.
