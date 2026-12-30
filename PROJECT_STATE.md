# 📌 PROJECT STATE — Music-C (Android & Android TV)

> File **Sổ Bàn Giao Sống** gắn liền thư mục dự án trên Google Drive & GitHub. Mọi máy tính và mọi tài khoản Antigravity đọc file này khi vào phiên và cập nhật lại khi chốt phiên — **không phụ thuộc lịch sử chat nội bộ, không cần bật máy cũ**.

- **Mã dự án (Repo):** `Music-C`
- **Phiên bản hiện tại:** `v2.6.0 (code 52)`
- **Phân loại:** Android / TV App
- **GitHub:** https://github.com/cuongqd85/Music-C (nhánh `main`, commit `69bf384`, Release `v2.6.0`)
- **Đường dẫn làm việc chính:** `G:\My Drive\Ca nhan\Antigravaty\Music App`
- **Thư mục Google Drive:** `G:\My Drive\Ca nhan\Antigravaty\Music App`
- **Cập nhật lần cuối:** `2026-12-30 15:13:00 +07:00` bởi máy `DESKTOP-8KDA9M5`
- **Ngữ cảnh chat gần nhất:** Phiên gần nhất: **Android Music-C Lossless Features Implementation** (`2026-12-13 18:04`, máy `DESKTOP-P8KVU5O`, 979 bước) — xem chi tiết tại `.antigravity/LAST_CHAT_HANDOFF.md`.

---

## 📥 Chỉ đạo mới từ Web / Điện thoại (Cloud Directives)
<!-- CLOUD_DIRECTIVES_START -->
_(Chưa có chỉ đạo mới từ Web Command Center — có thể thêm 24/7 tại https://khcc-social-pilot.cuongqd.workers.dev/#hub hoặc Telegram `/cmd Music-C <nội dung>`)_
<!-- CLOUD_DIRECTIVES_END -->

---

## ✅ Đã hoàn thành (Completed)
- Phát hành **`v2.6.0` (`versionCode 52`, `30.19 MB`)** lên GitHub (`main` commit `69bf384`, Release https://github.com/cuongqd85/Music-C/releases/tag/v2.6.0, SHA-256: `023f5d9f542f007b36f57f59be91648994ef41fab47ce7e8da271fbefb45bcac`): tích hợp nghe nhạc từ link YouTube & YouTube Music (Video lẻ & Playlist), tự chọn luồng audio chất lượng cao nhất (Opus 251/AAC), ưu tiên Phụ đề YouTube → LRCLIB → AI Lyrics, nút Chia sẻ `ACTION_SEND` từ app YouTube, tải Offline và hỗ trợ trên Music-C Studio (`docs/studio.html` / `docs/studio.js`). Đã pass `:app:testDebugUnitTest` (gồm 6/6 test mới trong `YouTubeSupportTest`) và `assembleRelease`.
- Phát hành v2.5.2 (versionCode 51, 13/12/2026) kèm self-host-build.yml và hướng dẫn tự build/Web Companion. Keystore music-c-release.jks và local.properties được giữ an toàn cục bộ trên Drive (không đẩy lên GitHub).

---

## 🚧 Đang làm dở (In Progress)
- Đã hoàn tất tinh gọn toàn bộ 5 hạng mục giao diện điện thoại (`FullPlayerScreen`, `MiniPlayerBar`, `HomeTab`, `SourcesTab`, `SettingsTab`, `LibraryTab` + dán nhanh Clipboard) và pass 100% `:app:testDebugUnitTest` (0 lỗi, 0 cảnh báo). Chờ người dùng xác nhận nâng lên `v2.6.1` (`versionCode = 53`), đóng gói APK & phát hành GitHub Release OTA.

---

## 🎯 Bước tiếp theo (Next Actions)
- [ ] Nâng lên `v2.6.1` (`versionCode = 53`), đóng gói Release APK và phát hành GitHub Release OTA khi người dùng xác nhận.
- [ ] Kiểm thử thực tế giao diện mới + tính năng YouTube trên điện thoại & Android TV.
- [ ] Tiếp tục tối ưu Android TV / Supabase sync khi cần; luôn giữ nguyên file music-c-release.jks trên Drive khi ký APK mới.

---

## 🧠 Quyết định kỹ thuật & Lưu ý quan trọng (Decisions & Constraints)
- Luôn chạy `git pull` trước khi sửa code nếu chuyển giữa nhiều máy; chờ biểu tượng Google Drive đồng bộ xong (dấu tích xanh) trước khi tắt máy.
- Không đưa file bí mật (`.env.local`, `secrets/`, `*.jks`, token) vào `PROJECT_STATE.md` hay GitHub.
