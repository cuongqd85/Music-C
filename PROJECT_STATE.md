# 📌 PROJECT STATE — Music-C (Android & Android TV)

> File **Sổ Bàn Giao Sống** gắn liền thư mục dự án trên Google Drive & GitHub. Mọi máy tính và mọi tài khoản Antigravity đọc file này khi vào phiên và cập nhật lại khi chốt phiên — **không phụ thuộc lịch sử chat nội bộ, không cần bật máy cũ**.

- **Mã dự án (Repo):** `Music-C`
- **Phiên bản hiện tại:** `v2.5.2 (code 51)`
- **Phân loại:** Android / TV App
- **GitHub:** https://github.com/cuongqd85/Music-C (nhánh `main`, commit `88c00f7`)
- **Đường dẫn làm việc chính:** `G:\My Drive\Ca nhan\Antigravaty\Music App`
- **Thư mục Google Drive:** `G:\My Drive\Ca nhan\Antigravaty\Music App`
- **Cập nhật lần cuối:** `2026-12-27 20:11:04 +07:00` bởi máy `DESKTOP-P8KVU5O`
- **Ngữ cảnh chat gần nhất:** Phiên gần nhất: **Android Music-C Lossless Features Implementation** (`2026-12-13 18:04`, máy `DESKTOP-P8KVU5O`, 979 bước) — xem chi tiết tại `.antigravity/LAST_CHAT_HANDOFF.md`.

---

## 📥 Chỉ đạo mới từ Web / Điện thoại (Cloud Directives)
<!-- CLOUD_DIRECTIVES_START -->
_(Chưa có chỉ đạo mới từ Web Command Center — có thể thêm 24/7 tại https://khcc-social-pilot.cuongqd.workers.dev/#hub hoặc Telegram `/cmd Music-C <nội dung>`)_
<!-- CLOUD_DIRECTIVES_END -->

---

## ✅ Đã hoàn thành (Completed)
- Phát hành v2.5.2 (versionCode 51, 13/12/2026) kèm self-host-build.yml và hướng dẫn tự build/Web Companion. Keystore music-c-release.jks và local.properties được giữ an toàn cục bộ trên Drive (không đẩy lên GitHub).

---

## 🚧 Đang làm dở (In Progress)
- Hiện sạch thay đổi theo mốc đóng gói `CP-2026-12-27-01` (sẵn sàng tiếp tục triển khai).

---

## 🎯 Bước tiếp theo (Next Actions)
- [ ] Tiếp tục tối ưu Android TV / Supabase sync khi cần; luôn giữ nguyên file music-c-release.jks trên Drive khi ký APK mới.

---

## 🧠 Quyết định kỹ thuật & Lưu ý quan trọng (Decisions & Constraints)
- Luôn chạy `git pull` trước khi sửa code nếu chuyển giữa nhiều máy; chờ biểu tượng Google Drive đồng bộ xong (dấu tích xanh) trước khi tắt máy.
- Không đưa file bí mật (`.env.local`, `secrets/`, `*.jks`, token) vào `PROJECT_STATE.md` hay GitHub.
