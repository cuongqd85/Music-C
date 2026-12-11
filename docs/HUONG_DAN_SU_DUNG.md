<p align="center">
  <img src="./icons/music_c_active.jpg" alt="Music-C Icon" width="110" />
</p>

# Hướng Dẫn Sử Dụng Music-C (v2.1.0) — Điện Thoại Android & Android TV

> **Lưu ý:** Trọng tâm ổn định hàng ngày là ứng dụng **Music-C trên điện thoại Android (Android 8.0+)**. Phiên bản dành cho **Android TV / Google TV** tiếp tục được nâng cấp mạnh trong bản `v2.0.0` (Âm thanh Hi-Fi, Karaoke toàn màn hình, AI tự rà Lyric) và vẫn đang được rà soát hoàn thiện thêm theo thực tế sử dụng.

---

## 1. Tải về & Cài đặt

1. Truy cập trang tải chính thức: **https://cuongqd85.github.io/Music-C/**  
   *(Hoặc tải trực tiếp từ GitHub Releases: https://github.com/cuongqd85/Music-C/releases/latest)*
2. Tải file **`Music-C-v2.1.0.apk`** (~29 MB — bản ARM tối ưu, đã tích hợp sẵn bộ giải mã FFmpeg Hi-Res).
3. Mở file APK trên điện thoại để cài đặt (nếu Android hỏi quyền *"Cài đặt ứng dụng không xác định"*, hãy cho phép).
4. **Cập nhật các bản sau:** Mở app → vào **Cài đặt → Kiểm tra cập nhật** để tự động tải bản mới, xác thực SHA-256 và cài đè giữ nguyên toàn bộ thư viện.

---

## 2. Làm quen 4 Tab chính trên Điện thoại

- **Trang chủ:** Xem nhanh các bài hát, album nghe gần đây và **Thống kê nghe nhạc cá nhân**.
- **Thư viện:** Duyệt toàn bộ nhạc theo **Bài hát, Album, Nghệ sĩ, Playlist**; hỗ trợ tìm kiếm nhanh, chỉnh sửa Metadata & ảnh bìa, và quản lý nhạc đã tải **Offline**.
- **Nguồn Cloud:** Thêm, quản lý, **Quét lại từng nguồn** hoặc **Quét lại tất cả** các thư mục nhạc từ Cloud và bộ nhớ máy.
- **Cài đặt:** Tùy chỉnh **10-band EQ & Audio Pro**, giao diện (Sáng / Tối / AMOLED), đồng bộ đám mây, sao lưu/khôi phục JSON, kết nối API AI/nhận diện sóng âm và kiểm tra cập nhật OTA.

---

## 3. Thêm kho nhạc Cloud & Quét lại tất cả (Mới ở v2.0.0)

1. Vào tab **Nguồn Cloud** → bấm **Thêm Link**.
2. Dán trực tiếp link thư mục hoặc file chia sẻ công khai từ một trong 6 nền tảng:
   - **Google Drive** *(dùng link công khai hoặc đăng nhập OAuth cho thư mục riêng tư)*
   - **OneDrive** (`1drv.ms`, `onedrive.live.com`, SharePoint)
   - **MEGA.nz** *(giải mã trực tiếp khi phát & tua bài FLAC/MP3 tức thì)*
   - **MediaFire**
   - **Fshare** *(hỗ trợ quét thư mục & đăng nhập tài khoản Fshare VIP)*
   - **Dropbox**
   *(Ngoài ra có thể thêm link HTTPS trực tiếp hoặc quét thư mục nhạc trong bộ nhớ máy.)*
3. App tự động quét đệ quy đa tầng — **mỗi thư mục con chứa nhạc tự động thành 1 Album riêng**.
4. **Quét lại tất cả, Chép về Drive tôi & Quản lý xóa hàng loạt (Mới ở v2.1.0):**
   - **Quét lại tất cả:** Bấm nút **Quét tất cả** ngay đầu mục *Địa chỉ nguồn đã lưu* để rà soát toàn bộ nguồn Cloud cùng lúc (giữ nguyên Yêu thích, lượt nghe, ảnh bìa và file Offline); link nào bị **mất hết bài (0 bài)** hoặc **lỗi truy cập** sẽ tự bật hộp thoại cảnh báo để bạn **Cập nhật link** hoặc **Xóa** ngay.
   - **Chép về Drive tôi (server-side):** Trên các nguồn Google Drive chia sẻ dễ bị giới hạn lượt tải 24h (`downloadQuotaExceeded`), bấm **Chép về Drive tôi** để sao chép thẳng cả Album vào `Music-C Personal` trên Google Drive cá nhân của bạn (chạy ngay trên máy chủ Google, không tốn mạng điện thoại) và **tự động xóa nguồn link cũ** sau khi xong. *(Yêu cầu bật quyền ghi Google Drive trong Cài đặt → Vượt giới hạn lượt tải Google Drive và đăng nhập lại Google Drive.)*
   - **Lịch sử nguồn gốc & Xóa hàng loạt:** Hiển thị rõ mỗi Album được trích từ nguồn gốc nào kèm nút **Xóa cả nhóm** (xóa 1 phát mọi Album con của cùng 1 link cha). Cả tab **Nguồn Cloud** và **Thư viện → Album** đều có chế độ **Chọn nhiều (tick checkbox)** — riêng mục Album có thêm nút chọn nhanh **Album ≤ 2 bài** để dọn các album lẻ chỉ trong 1 chạm.

---

## 4. Âm thanh Hi-Res, Lời bài hát, AI & Android TV

- **Âm thanh Hi-Res & 10-band EQ:** Phát thẳng FLAC / WAV / ALAC / MP3 / AAC / OGG / OPUS không nén lại; hỗ trợ **10-band EQ**, Bass/Treble, Limiter chống rè, **Auto-EQ** tự đổi theo từng tai nghe/loa Bluetooth, **Skip Silence** và **Crossfade 0–5s**.
- **Lời bài hát đồng bộ & Nhận diện AI:** Đọc lời nhúng trong file, tự tải `.lrc` đồng bộ từ **LRCLIB** (chạm dòng để tua), hỗ trợ nhận diện sóng âm (AudD / ACRCloud) và AI (Gemini, Groq Whisper, OpenRouter, OpenAI).
- **Mới trên Android TV (v2.0.0):**
  - **AI tự rà lấy Lyric trên TV:** Khi bài hát chưa có lời trên LRCLIB (hoặc tên file chưa chuẩn), TV tự động dùng AI / Sóng âm từ Kho khóa E2E để nhận diện và tải lời; hỗ trợ nút **AI rà list** cho cả hàng đợi và tùy chọn bật/tắt trong **Cài đặt TV → Giao diện & Lyrics**.
  - Hỗ trợ chế độ **Karaoke toàn màn hình**, **Pure Direct PCM / 64-bit Software EQ** và chuyển phiên Google Drive E2E qua mã ghép đôi 8 ký tự.
- **Nghe Offline & Android Auto:** Tải từng bài hoặc cả Album nghe khi mất mạng; hỗ trợ **Widget màn hình chính (4×1 / 4×2)** và **Android Auto** trên xe hơi.

---

## 5. Dùng Web Companion trên Máy tính (PC)

1. Mở trình duyệt trên máy tính, truy cập link rút gọn dễ nhớ: **https://is.gd/musicc_pc**  
   *(Hoặc link đầy đủ: https://cuongqd85.github.io/Music-C/companion.html)*
2. Nhập danh sách nguồn Cloud, tài khoản Fshare VIP hoặc AI API Keys trên máy tính cho tiện thao tác.
3. Dữ liệu nhạy cảm được **mã hóa đầu cuối E2E (`PBKDF2-HMAC-SHA256` + `AES-256-GCM`)** trước khi đồng bộ sang điện thoại trong chưa tới 1 giây (không tải file nhạc lên máy chủ).

---

## 6. Bảo mật & Quyền riêng tư

- Không quảng cáo, không theo dõi người dùng.
- Token Google Drive, tài khoản Fshare VIP và API Keys được mã hóa cục bộ bằng **Android Keystore (AES-256-GCM)**.
