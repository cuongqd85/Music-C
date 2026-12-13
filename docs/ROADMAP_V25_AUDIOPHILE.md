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
- **Trạng thái**: `[ ] Chưa bắt đầu`
- **File trọng tâm**:
  - DSP: `app/src/main/kotlin/com/cloudpulse/music/audio/HiFiSoftwareEqAudioProcessor.kt`, `AudioEqModels.kt`, `AudioEqController.kt`, `AudioSignalPathFormatter.kt`
  - UI & Sync: `app/src/main/kotlin/com/cloudpulse/music/ui/eq/EqualizerScreen.kt`, `app/src/main/kotlin/com/cloudpulse/music/sync/CloudSyncManager.kt`, `TvSettingsScreen.kt`
  - Embedded CUE: `app/src/main/kotlin/com/cloudpulse/music/domain/cue/CueSheetParser.kt`, `CueAlbumExpander.kt`, `app/src/main/kotlin/com/cloudpulse/music/audio/EmbeddedLyricsReader.kt` (tận dụng parser FLAC metadata blocks đã có), `LibraryRepository.kt`, `GoogleDriveProvider.kt`
  - Unit Tests: `HiFiDspCoreTest.kt`, `CueSheetParserTest.kt`, `FlacEmbeddedCueReaderTest.kt` (mới)
- **Nhiệm vụ chi tiết**:
  - [ ] **BS2B Headphone Crossfeed (64-bit DSP)**: Tích hợp 3 mức cài đặt sẵn chuẩn Bauer Stereophonic-to-Binaural (`Off` / `Default 700 Hz 4.5 dB` / `CMoy 700 Hz 6.0 dB` / `Jan Meier 650 Hz 9.5 dB`) trực tiếp trong `HiFiDspCore` (xử lý 64-bit stereo với low-pass cross-channel + high-boost bù năng lượng, 0 phân bổ bộ nhớ trong vòng lặp audio).
  - [ ] **Channel Balance (L/R) & Mono/Stereo Toggle**: Chỉnh cân bằng trái/phải (`-1.0` đến `+1.0`, bước `0.05`) và chế độ Mono an toàn trong `HiFiDspCore`; cập nhật `AudioSignalPathFormatter` hiển thị badge `BS2B` / `L/R` trên đường dẫn tín hiệu Hi-Res.
  - [ ] **PEQ Auto-Preamp thông minh (Anti-Clipping)**: Nút 1 chạm tự tính Preamp âm bằng `-max(0, peakGainDb + 0.5 dB)` từ đường cong đáp tuyến tổng hợp `samplePeqCurveDb` để chống vỡ tiếng tuyệt đối.
  - [ ] **Đồng bộ cài đặt DSP mới**: Lưu & đồng bộ `crossfeedMode`, `channelBalance`, `monoDownmix` trong `user_settings.eq_settings` JSONB (không cần sửa schema Supabase hay Room DB).
  - [ ] **Đọc Embedded `CUESHEET` trong file `.flac`**:
    - Viết pure-Kotlin `FlacEmbeddedCueReader` phân tích metadata block `VORBIS_COMMENT` (`CUESHEET=...`) và `CUESHEET` (block type 5) từ file `.flac` cục bộ hoặc đọc 128 KB đầu qua HTTP Range từ Google Drive/Cloud.
    - Khi thư mục không có file `.cue` rời, tự động kiểm tra Embedded CUE cho các file `.flac` dung lượng lớn (`>= 20 phút` hoặc `>= 100 MB`) để tách thành các track ảo CUE giống hệt file `.cue` rời.
  - [ ] **Unit Test bắt buộc**: Test đáp ứng tần số BS2B Crossfeed, Channel Balance/Mono, Auto-Preamp, và `FlacEmbeddedCueReader` (Vorbis `CUESHEET` tiếng Việt có dấu + FLAC binary `CUESHEET` block).
- **Tiêu chí hoàn thành (DoD)**:
  - `$env:JAVA_HOME = 'C:\Program Files\Android\Android Studio\jbr'; .\gradlew.bat :app:testDebugUnitTest` → `BUILD SUCCESSFUL` (0 errors, 0 Kotlin warnings).

---

## Batch 2 — Web Studio (`docs/studio.html`): Parametric EQ trên PC & Quản lý CUE
- **Trạng thái**: `[ ] Chưa bắt đầu`
- **File trọng tâm**:
  - `docs/studio.html`, `docs/studio.js`, `docs/studio.css`, `docs/sw.js`
  - `app/src/main/kotlin/com/cloudpulse/music/audio/BuiltInAutoEqCatalog.kt` (đối chiếu đồng bộ danh sách 11 hồ sơ tai nghe & công thức `peqPresetsMap`)
- **Nhiệm vụ chi tiết**:
  - [ ] **Web Audio API Parametric EQ Engine (`AudioContext` + chuỗi `BiquadFilterNode` + `GainNode` Preamp)**:
    - Nối trực tiếp vào `<audio>` của Web Studio (có bật/tắt Bypass tức thì, không gián đoạn phát nhạc).
    - Hỗ trợ đầy đủ 10 band `PK` (`peaking`), `LS` (`lowshelf`), `HS` (`highshelf`) + Preamp dB + vẽ đồ thị đáp tuyến SVG trực quan.
  - [ ] **Đồng bộ 2 chiều Preset PEQ với Phone & Android TV qua Supabase**:
    - Đọc/ghi trực tiếp `peqPresetsMap` trong `user_settings.eq_settings` khớp 100% cấu trúc của `CloudSyncManager.kt`.
    - Tích hợp sẵn bộ **11 hồ sơ AutoEq (Harman Target)** + nút **Nhập/Xuất file `.txt` Equalizer APO** ngay trên Web Studio.
  - [ ] **Quản lý & Xuất file `.cue` trong Web Studio**:
    - Xem bảng mốc thời gian `INDEX 01` của album CUE, cho phép chỉnh tên bài / ca sĩ hoặc tải về file `.cue` chuẩn UTF-8 đã chỉnh sửa.
  - [ ] Bump cache Service Worker (`docs/sw.js` & `docs/studio.html`) và kiểm chứng `node --check` + Node unit test cho PEQ parser/sync JS.
- **Tiêu chí hoàn thành (DoD)**:
  - Không sửa code Android ở Batch này.
  - `node --check docs/studio.js` & `node --check docs/sw.js` sạch, Node test cho PEQ/AutoEq JS pass 100%.

---

## Batch 3 — Build, Đóng gói & Phát hành chính thức `v2.5.0` (`versionCode = 49`)
- **Trạng thái**: `[ ] Chưa bắt đầu`
- **Nhiệm vụ chi tiết**:
  - [ ] Bump `versionCode = 49`, `versionName = "2.5.0"` trong `app/build.gradle.kts`.
  - [ ] Chạy `:app:testDebugUnitTest` và `:app:assembleRelease` xác nhận `BUILD SUCCESSFUL`.
  - [ ] Đóng gói `dist/Music-C-v2.5.0.apk`, tính SHA-256, tạo `dist/release-notes-v2.5.0.md` chuẩn OTA.
  - [ ] Đồng bộ mã nguồn sạch + `docs/` lên `main` và phát hành GitHub Release `v2.5.0` kèm file APK.
