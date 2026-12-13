<p align="center">
  <img src="docs/icons/music_c_active.jpg" alt="Music-C Icon" width="120" style="border-radius: 24px;" />
</p>

<h1 align="center">Music-C</h1>

<p align="center">
  <b>Trình nghe nhạc Cloud &amp; Lossless Android Native (Kotlin · Jetpack Compose · Media3)</b><br/>
  <i>Native Android Hi-Res &amp; Multi-Cloud Music Player — Zero Ads, Local-First, E2E Encrypted Sync</i>
</p>

---

## ✨ Tính năng nổi bật / Key Features

| Nhóm tính năng | Chi tiết |
| :--- | :--- |
| **☁️ 6 Kho nhạc Cloud phổ biến** | **Google Drive** (OAuth thư mục riêng tư & link công khai), **OneDrive** (`1drv.ms`, `onedrive.live.com`, SharePoint), **MEGA.nz** (**giải mã AES-128-CTR trực tiếp theo luồng HTTP Range 206** — tua FLAC/MP3 tức thì!), **MediaFire**, **Fshare** (quét thư mục + đăng nhập Fshare VIP mã hóa cục bộ), **Dropbox** (`raw=1`) và URL HTTPS / bộ nhớ máy. |
| **📁 Quét thư mục đa tầng thành Album** | Tự động duyệt đệ quy — **mỗi thư mục con chứa nhạc trở thành 1 Album riêng**. Hỗ trợ nút **Quét lại (Re-scan)** cập nhật bài mới mà giữ nguyên 100% Yêu thích, lượt nghe, ảnh bìa và file Offline. |
| **🎚️ Âm thanh Lossless, PEQ 64-bit & AutoEq** | Phát trực tiếp **FLAC / WAV / APE / ALAC / MP3 / AAC / OGG / OPUS** (tích hợp FFmpeg Hi-Res). Hỗ trợ **Parametric EQ (PEQ) 64-bit tối đa 10 band** (`Peak`, `Low-Shelf`, `High-Shelf`) + Preamp, **11 hồ sơ AutoEq (Harman Target)** tích hợp sẵn, **nhập & xuất file `.txt` chuẩn Equalizer APO**, tự gán preset theo tai nghe / USB DAC, đồng bộ Phone ↔ TV, **Skip Silence** & **Crossfade / Gapless**. |
| **💿 Hỗ trợ CUE Sheet nguyên đĩa** | Tự động đọc file **`.cue` + `.flac` / `.wav` / `.ape`** (hỗ trợ UTF-8, UTF-8 BOM, UTF-16, Windows-1252, chuẩn 75 fps) trên bộ nhớ máy, Cloud và **Web Studio**: tách thành các track ảo trong cùng Album, phát/tua/chuyển bài chính xác bằng Media3 `ClippingConfiguration`, khớp lời `.lrc` riêng từng bài và **tải Offline dùng chung 1 file đĩa gốc**. |
| **🎤 Lyrics Studio khóa cứng & AI** | Đọc lời nhúng + tải `.lrc` từ **LRCLIB**, biên tập & **Tap-Sync Karaoke** trên **Web Studio PC** rồi đồng bộ khóa cứng (`🔒 Studio`) xuống Điện thoại & Android TV. Hỗ trợ nhận diện sóng âm (**AudD / ACRCloud**) và đa AI (**Gemini, Groq Whisper, OpenRouter, OpenAI**). |
| **💻 Music-C Web Studio (PWA) & Đồng bộ E2E** | **Web Studio (`docs/studio.html`)** cài được như App Desktop để nghe nhạc trực tiếp từ Google Drive (gồm cả album CUE), **gom nhiều Album nhỏ thành 1 Album lớn** và biên tập Lyrics; kết hợp **Web Companion (`docs/companion.html`)** đồng bộ nguồn, EQ & API Keys bằng **mã hóa đầu cuối E2E (`PBKDF2-HMAC-SHA256` + `AES-256-GCM`)**. |
| **📺 Android TV, Tải Offline & Android Auto** | **1 file Universal APK** cho Điện thoại & **Android TV / Google TV** (giao diện 10-foot D-Pad, ghép đôi QR, Karaoke phòng khách). Tải Offline từng bài / cả Album (dùng chung file đĩa cho CUE), **Home Screen Widget (4×1 / 4×2)**, **Thống kê cá nhân**, giao diện **Sáng / Tối / AMOLED** & **Android Auto**. |
| **🚀 Tự cập nhật OTA miễn phí** | Tự động kiểm tra bản mới qua **GitHub Releases API** (fallback Supabase), xác thực toàn vẹn **SHA-256** và cài đè giữ nguyên toàn bộ thư viện. |

---

## 📲 Tải về & Cài đặt / Download & Install

1. Mở mục **[Releases](https://github.com/cuongqd85/Music-C/releases/latest)** và tải file **`Music-C-v2.4.0.apk`** (~29 MB — Universal APK cho Điện thoại & Android TV, tích hợp sẵn FFmpeg Hi-Res, yêu cầu **Android 8.0 / API 26+**).
2. Cài đặt file APK trên điện thoại/TV (bật *"Cài đặt ứng dụng không xác định"* cho trình duyệt/trình quản lý tệp nếu Android hỏi).
3. Mở **Music-C** → vào tab **Nguồn Cloud** → bấm **Thêm Link** để dán trực tiếp link thư mục chia sẻ Google Drive / OneDrive / MEGA / MediaFire / Fshare mà **không cần đăng nhập**.
4. Từ các phiên bản sau, vào **Cài đặt → Kiểm tra cập nhật** để tự cập nhật OTA (tự xác thực SHA-256) ngay trong ứng dụng.

### 💻 Dùng Music-C trên Máy Tính Bàn (PC / PWA)
- **Music-C Web Studio (Nghe nhạc, CUE Sheet, Gom Album, Lyrics Tap-Sync)**: **https://cuongqd85.github.io/Music-C/studio.html**
- **Web Companion (Đồng bộ nguồn & API Keys mã hóa E2E)**: **https://cuongqd85.github.io/Music-C/companion.html**
- **Trang chủ tải APK & giới thiệu**: **https://cuongqd85.github.io/Music-C/**
- **Hướng dẫn sử dụng chi tiết**: [`docs/HUONG_DAN_SU_DUNG.md`](docs/HUONG_DAN_SU_DUNG.md)
- Hoặc chạy cục bộ trên Windows không cần cài Node/Python: nhấp đúp [`web-companion/Mo_Web_MusicC.bat`](web-companion/Mo_Web_MusicC.bat).

---

## 🛠️ Hướng dẫn Tự Build & Phát hành GitHub Release / Developer Guide

### 1. Yêu cầu môi trường
- **JDK 17** (OpenJDK 17) & **Android SDK (compileSdk 36)**
- Sao chép [`local.properties.example`](local.properties.example) thành `local.properties` và điền thông tin của riêng bạn (`local.properties` đã bị chặn trong `.gitignore`, tuyệt đối không commit!).

```properties
# Ví dụ cấu hình OTA qua GitHub Releases trong local.properties:
GITHUB_RELEASES_REPO=cuongqd85/Music-C
APP_GITHUB_URL=https://github.com/cuongqd85/Music-C
```

### 2. Tạo Release Keystore cố định (1 lần duy nhất)
Để mọi người dùng tải từ GitHub có thể cập nhật đè mượt mà ở các phiên bản sau, hãy tạo 1 Keystore cục bộ (lưu dự phòng cẩn thận, **không bao giờ đẩy lên GitHub**):

```powershell
keytool -genkeypair -v -keystore music-c-release.jks -keyalg RSA -keysize 2048 -validity 10000 -alias music-c
```

Sau đó khai báo 4 dòng `RELEASE_STORE_FILE`, `RELEASE_STORE_PASSWORD`, `RELEASE_KEY_ALIAS`, `RELEASE_KEY_PASSWORD` trong `local.properties`.

### 3. Build, Kiểm thử & Đóng gói GitHub Release
```powershell
# Chạy biên dịch Debug + toàn bộ Unit Tests
.\gradlew.bat assembleDebug testDebugUnitTest --no-daemon

# Đóng gói APK Release (R8 minify + FFmpeg Hi-Res ~29 MB) + tạo sẵn SHA-256 & Release Notes trong dist/
.\scripts\build_github_release.ps1 -Changelog "- Mô tả thay đổi của phiên bản mới"
```

Tạo một **GitHub Release** mới (ví dụ tag `v2.4.0`), kéo thả file `dist/Music-C-v2.4.0.apk` lên và dán nội dung từ `dist/release-notes-v2.4.0.md` — ứng dụng trên điện thoại/TV của tất cả người dùng sẽ tự nhận thông báo cập nhật và xác thực SHA-256!

### 4. Cấu hình GitHub Pages & Supabase Auth Redirect
1. Trong **GitHub Repo → Settings → Pages**: chọn **Deploy from a branch** → branch `main`, thư mục **`/docs`**.
2. Trong **Supabase Dashboard → Authentication → URL Configuration → Redirect URLs**, thêm:
   - `https://cuongqd85.github.io/Music-C/auth-confirmed.html`
   - `com.cloudpulse.music://auth-callback`

---

## 🔒 Bảo mật & Quyền riêng tư / Privacy & Security
- Không quảng cáo, không theo dõi, không bán dữ liệu. Xem chi tiết tại [`docs/privacy-policy.html`](docs/privacy-policy.html).
- Google Drive OAuth token, tài khoản Fshare VIP và AI/Fingerprint API Keys được mã hóa cục bộ bằng **Android Keystore (AES-256-GCM)**.
- Khi bật đồng bộ API Keys qua Web Companion, khóa được mã hóa đầu cuối (E2E) bằng **PBKDF2-HMAC-SHA256 (120.000 vòng) + AES-256-GCM** ngay trên thiết bị trước khi lưu lên Supabase.

---

## ❤️ Tác giả & Ủng hộ / Credit & Donate
- Phát triển bởi **Mr Cuong & Music-C Team**.
- Bạn có thể xem thông tin thư viện mã nguồn mở & ủng hộ dự án ngay trong ứng dụng tại **Cài đặt → Giới thiệu & Ủng hộ (Credit / Donate)**.

## 📄 Giấy phép / License
Phát hành theo giấy phép **MIT License** — xem chi tiết tại [`LICENSE`](LICENSE).
