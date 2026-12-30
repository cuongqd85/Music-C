# 📌 PROJECT STATE — Music-C (Android & Android TV)

> File **Sổ Bàn Giao Sống** gắn liền thư mục dự án trên Google Drive & GitHub. Mọi máy tính và mọi tài khoản Antigravity đọc file này khi vào phiên và cập nhật lại khi chốt phiên — **không phụ thuộc lịch sử chat nội bộ, không cần bật máy cũ**.

- **Mã dự án (Repo):** `Music-C`
- **Phiên bản hiện tại:** `v2.6.0 (code 52 — đã đóng gói cục bộ, chưa đẩy GitHub)`
- **Phân loại:** Android / TV App
- **GitHub:** https://github.com/cuongqd85/Music-C (nhánh `main`, commit `88c00f7`)
- **Đường dẫn làm việc chính:** `G:\My Drive\Ca nhan\Antigravaty\Music App`
- **Thư mục Google Drive:** `G:\My Drive\Ca nhan\Antigravaty\Music App`
- **Cập nhật lần cuối:** `2026-12-30 14:03:00 +07:00` bởi máy `DESKTOP-8KDA9M5`
- **Ngữ cảnh chat gần nhất:** Phiên gần nhất: **Android Music-C Lossless Features Implementation** (`2026-12-13 18:04`, máy `DESKTOP-P8KVU5O`, 979 bước) — xem chi tiết tại `.antigravity/LAST_CHAT_HANDOFF.md`.

---

## 📥 Chỉ đạo mới từ Web / Điện thoại (Cloud Directives)
<!-- CLOUD_DIRECTIVES_START -->
_(Chưa có chỉ đạo mới từ Web Command Center — có thể thêm 24/7 tại https://khcc-social-pilot.cuongqd.workers.dev/#hub hoặc Telegram `/cmd Music-C <nội dung>`)_
<!-- CLOUD_DIRECTIVES_END -->

---

## ✅ Đã hoàn thành (Completed)
- Phát hành v2.5.2 (versionCode 51, 13/12/2026) kèm self-host-build.yml và hướng dẫn tự build/Web Companion. Keystore music-c-release.jks và local.properties được giữ an toàn cục bộ trên Drive (không đẩy lên GitHub).
- **Tích hợp nghe nhạc từ link YouTube (Video & Playlist) chất lượng cao nhất kèm lời đồng bộ** (`NewPipeExtractor v0.27.1`, `YouTubeProvider`, `YouTubeHelpers`, `CloudAuthDataSource`, `OfflineDownloadWorker`, `LyricsRepository` ưu tiên Phụ đề YouTube → LRCLIB → AI Lyrics, Android Share `ACTION_SEND`, và Music-C Studio `docs/studio.html` / `docs/studio.js`) — đã pass toàn bộ `:app:testDebugUnitTest` (gồm 6/6 test mới trong `YouTubeSupportTest`).

---

## 🚧 Đang làm dở (In Progress)
- Đã nâng lên **`v2.6.0` (`versionCode = 52`)** và đóng gói xong **`dist/Music-C-v2.6.0.apk` (`30.19 MB`, SHA-256: `023f5d9f542f007b36f57f59be91648994ef41fab47ce7e8da271fbefb45bcac`)** để cài chạy thử cục bộ. Chưa commit/push GitHub Release (chờ người dùng test xong và xác nhận phát hành).

---

## 🎯 Bước tiếp theo (Next Actions)
- [ ] Cài đặt thử `dist/Music-C-v2.6.0.apk` (test dán link Video/Playlist YouTube, Share từ app YouTube, lời đồng bộ Phụ đề YouTube -> LRCLIB, tải Offline); sau khi đạt yêu cầu thì đẩy commit & phát hành GitHub Release `v2.6.0`.
- [ ] Tiếp tục tối ưu Android TV / Supabase sync khi cần; luôn giữ nguyên file music-c-release.jks trên Drive khi ký APK mới.

---

## 🧠 Quyết định kỹ thuật & Lưu ý quan trọng (Decisions & Constraints)
- Luôn chạy `git pull` trước khi sửa code nếu chuyển giữa nhiều máy; chờ biểu tượng Google Drive đồng bộ xong (dấu tích xanh) trước khi tắt máy.
- Không đưa file bí mật (`.env.local`, `secrets/`, `*.jks`, token) vào `PROJECT_STATE.md` hay GitHub.
