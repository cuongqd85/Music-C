<p align="center">
  <img src="./icons/music_c_active.jpg" alt="Music-C Icon" width="110" />
</p>

# Hướng Dẫn Sử Dụng Music-C (v2.4.0) — Điện Thoại Android, Android TV & Web Studio

> **Tổng quan:** **Music-C** là hệ sinh thái nghe nhạc Cloud & Lossless không quảng cáo gồm **1 file Universal APK** cho Điện thoại Android (`Android 8.0+`) & Android TV / Google TV, kết hợp **Music-C Web Studio (PWA)** trên máy tính (PC) để nghe nhạc, gom Album và biên tập Lyrics đồng bộ xuống mọi thiết bị.

---

## 1. Tải về & Cài đặt

1. Truy cập trang tải chính thức: **https://cuongqd85.github.io/Music-C/**  
   *(Hoặc tải trực tiếp từ GitHub Releases: https://github.com/cuongqd85/Music-C/releases/latest)*
2. Tải file **`Music-C-v2.4.0.apk`** (~29.3 MB — bản Universal APK tích hợp sẵn bộ giải mã FFmpeg Hi-Res cho FLAC / WAV / APE / ALAC).
3. Mở file APK trên điện thoại hoặc Android TV để cài đặt (cho phép *"Cài đặt ứng dụng không xác định"* nếu hệ thống hỏi).
4. **Cập nhật các bản sau:** Mở app → vào **Cài đặt → Kiểm tra cập nhật** để tự động tải bản mới, xác thực **SHA-256** và cài đè giữ nguyên 100% thư viện, playlist, lời bài hát và preset EQ.

---

## 2. Làm quen 4 Tab chính trên Điện thoại

- **Trang chủ:** Xem nhanh các bài hát, album nghe gần đây và **Thống kê nghe nhạc cá nhân**.
- **Thư viện:** Duyệt toàn bộ nhạc theo **Bài hát, Album, Nghệ sĩ, Playlist**; hỗ trợ tìm kiếm nhanh, chỉnh sửa Metadata & ảnh bìa, chọn nhiều để xóa nhanh (có nút chọn nhanh **Album ≤ 2 bài**) và quản lý nhạc đã tải **Offline**.
- **Nguồn Cloud:** Thêm, quản lý, **Quét lại từng nguồn**, **Quét lại tất cả** hoặc **Chép về Drive tôi** cho các thư mục nhạc từ Cloud và bộ nhớ máy.
- **Cài đặt:** Tùy chỉnh **Parametric EQ 64-bit / AutoEq**, giao diện (Sáng / Tối / AMOLED), đồng bộ đám mây (Phone ↔ TV ↔ PC), sao lưu/khôi phục JSON, kết nối API AI/nhận diện sóng âm và kiểm tra cập nhật OTA.

---

## 3. Thêm kho nhạc Cloud & Hỗ trợ CUE Sheet nguyên đĩa

1. Vào tab **Nguồn Cloud** → bấm **Thêm Link** và dán link thư mục/file từ 1 trong 6 nền tảng:
   - **Google Drive** *(link công khai hoặc đăng nhập OAuth cho thư mục riêng tư)*
   - **OneDrive** (`1drv.ms`, `onedrive.live.com`, SharePoint)
   - **MEGA.nz** *(giải mã AES-128-CTR trực tiếp khi phát & tua bài FLAC/MP3 tức thì)*
   - **MediaFire**, **Fshare** *(quét thư mục & đăng nhập Fshare VIP)*, **Dropbox**
   *(Ngoài ra có thể thêm URL HTTPS trực tiếp hoặc quét thư mục trong bộ nhớ máy.)*
2. **Quét thư mục đa tầng & CUE Sheet (`.cue` + `.flac` / `.wav` / `.ape`):**
   - Mỗi thư mục con chứa nhạc tự động trở thành **1 Album riêng**.
   - Nếu thư mục (Local hoặc Cloud) chứa file **`.cue`** đi kèm file nhạc nguyên đĩa (`.flac`, `.wav`, `.ape`), Music-C tự động giải mã tiếng Việt (UTF-8 / UTF-8 BOM / UTF-16 / Windows-1252) và **tách thành từng bài hát ảo trong cùng Album** với thời điểm bắt đầu/kết thúc chính xác (75 frames/giây).
   - Khi phát, tua, tự chuyển bài hoặc khớp lời `.lrc`, mỗi bài tách từ `.cue` hoạt động độc lập như file rời.
   - **Tải Offline thông minh cho album CUE:** Chỉ tải **1 lần duy nhất** file đĩa gốc dùng chung cho mọi track trong album; khi xóa từng track, file đĩa chỉ bị xóa khỏi bộ nhớ khi không còn track nào tham chiếu.
3. **Quét lại tất cả & Chép về Drive tôi:**
   - **Quét tất cả:** Rà soát toàn bộ nguồn Cloud mà vẫn giữ nguyên Yêu thích, lượt nghe, ảnh bìa và file Offline; tự cảnh báo các link bị lỗi/0 bài để cập nhật hoặc xóa ngay.
   - **Chép về Drive tôi (server-side):** Sao chép thẳng album chia sẻ Google Drive vào `Music-C Personal` trên Drive cá nhân của bạn để tránh lỗi giới hạn lượt tải 24h (`downloadQuotaExceeded`).

---

## 4. Parametric EQ (PEQ) 64-bit & Kho hồ sơ AutoEq (Mới ở v2.4.0)

1. Mở **Cài đặt → Equalizer & Audio Pro** (hoặc nút **EQ** trên màn hình phát nhạc).
2. **Kho 11 tai nghe AutoEq tích hợp sẵn (Harman Target):**
   - Bấm **Kho tai nghe AutoEq** để tìm/lọc và áp dụng ngay trong 1 chạm cho các mẫu phổ biến: Sony WH-1000XM5 / WH-1000XM4 / WF-1000XM5, Apple AirPods Pro 2, Sennheiser HD 600 / HD 650, Audio-Technica ATH-M50x, Moondrop Aria / Chu II, Truthear Hexa, Koss Porta Pro.
3. **Nhập & Xuất file AutoEq / Equalizer APO (`.txt`):**
   - Bấm **Nhập AutoEq (.txt / dán text)** để chọn file `.txt` từ máy hoặc dán trực tiếp nội dung chuẩn Equalizer APO (`Preamp`, `PK`, `LS`/`LSC`, `HS`/`HSC`), xem trước đồ thị đáp tuyến và lưu thành Preset tùy chỉnh.
   - Có thể **chỉnh tay từng band** (`Fc`, `Gain`, `Q`, kiểu bộ lọc, bật/tắt từng band) tối đa 10 band, **gán tự động theo từng tai nghe / USB DAC**, hoặc bấm **Xuất `.txt` / Chia sẻ** để lưu hồ sơ PEQ của bạn dùng trên PC/thiết bị khác.
4. Preset PEQ tự động **đồng bộ qua Cloud Sync (Phone ↔ Android TV)** và hiển thị rõ nhãn `PEQ` trên giao diện TV.

---

## 5. Music-C Web Studio (PWA) & Web Companion trên Máy tính (PC)

- **Music-C Web Studio (Khuyên dùng):** **https://cuongqd85.github.io/Music-C/studio.html**
  - Cài được như một ứng dụng độc lập trên Windows/Mac (bấm nút **Cài App lên PC**).
  - **Nghe nhạc & CUE Sheet trực tiếp trên Google Drive:** Tự động tách album `.cue`, chuyển bài tức thì cùng đĩa không cần tải lại stream, hỗ trợ thanh tiến độ/tua riêng cho từng bài.
  - **Quản lý & Gom nhiều Album nhỏ thành 1 Album lớn:** Lọc nhanh các album ít bài (`≤ 2 bài`), gom nhiều folder Google Drive vào 1 folder Album đích ngay trên máy chủ Google và đồng bộ sạch xuống Phone & TV.
  - **Lyrics Studio & Tap-Sync Karaoke:** Tìm lời trên LRCLIB hoặc dán lời thường rồi bấm phím `Space` theo nhịp nhạc đang phát để chấm mốc `[mm:ss.xx]`, dịch offset `±100ms / ±500ms / ±1s`, sau đó bấm **Lưu & Khóa Studio (`🔒 Studio`)** để đồng bộ cứng xuống Điện thoại và Android TV (không bị auto-fetch ghi đè).
- **Web Companion (Đồng bộ API Keys E2E):** **https://cuongqd85.github.io/Music-C/companion.html** *(link rút gọn: **https://is.gd/musicc_pc**)*
  - Nhập danh sách nguồn Cloud, tài khoản Fshare VIP hoặc AI API Keys trên PC; dữ liệu nhạy cảm được **mã hóa đầu cuối E2E (`PBKDF2-HMAC-SHA256` + `AES-256-GCM`)** trước khi đồng bộ sang điện thoại & TV.

---

## 6. Android TV, Android Auto & Bảo mật

- **Android TV / Google TV:** Giao diện 16:9 điều khiển 100% bằng Remote D-Pad, Karaoke toàn màn hình hiển thị huy hiệu `🔒 Studio`, AI tự rà lấy Lyric, chuyển phiên Google Drive E2E bằng mã ghép đôi và đồng bộ tự động (Reconcile) với điện thoại.
- **Android Auto & Widget:** Duyệt thư viện trực tiếp trên màn hình xe hơi và điều khiển qua Widget màn hình chính (`4×1 / 4×2`).
- **Quyền riêng tư:** Không quảng cáo, không theo dõi người dùng. OAuth token, tài khoản Fshare VIP và API Keys chỉ lưu mã hóa **AES-256-GCM (Android Keystore)** cục bộ hoặc trong kho E2E của riêng bạn.
