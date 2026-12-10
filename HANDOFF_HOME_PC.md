# Hướng dẫn Chuyển Dự án về Máy tính Ở nhà & Remote Trực tiếp TV TCL

## 1. Trạng thái hiện tại của Dự án (đã đồng bộ sẵn sàng)
- **Phiên bản mới nhất đã phát hành**: `v1.7.1` (`versionCode = 35`) — **156/156 Unit Tests pass (0 lỗi, 0 cảnh báo Kotlin)**.
- **GitHub Releases**: https://github.com/cuongqd85/Music-C/releases/tag/v1.7.1
- **GitHub Repo (mã nguồn sạch)**: https://github.com/cuongqd85/Music-C
- **Web Companion**: https://cuongqd85.github.io/Music-C/companion.html
- **Supabase Project Ref**: `ukyqmabaqqlbumqevofg`
- **Báo cáo đánh giá & kế hoạch nâng cấp TV `v1.8.0`**: [`docs/ANDROID_TV_AUDIT_V180.md`](docs/ANDROID_TV_AUDIT_V180.md)

---

## 2. Mở lại dự án trên Máy tính Ở nhà (2 cách)

### Cách A — Dùng Google Drive Desktop (Nhanh nhất, có sẵn đủ file bí mật)
1. Mở đúng thư mục đã đồng bộ trên Google Drive:
   `G:\My Drive\Ca nhan\Antigravaty\Music App` (hoặc ổ Google Drive tương ứng trên máy ở nhà).
2. Thư mục này **đã có sẵn** `local.properties`, `music-c-release.jks` (Release Keystore cố định) và `dist/Music-C-v1.7.1.apk`.
3. Kiểm tra lại dòng `sdk.dir=...` trong `local.properties` (chỉnh lại nếu tên user Windows ở máy nhà khác `Mr Cuong`).

### Cách B — Tải từ GitHub (nếu máy ở nhà không dùng Google Drive Desktop)
1. Clone hoặc tải ZIP từ: `https://github.com/cuongqd85/Music-C`
2. Chép **2 file bí mật** từ Google Drive vào thư mục gốc dự án *(2 file này tuyệt đối không đẩy lên GitHub công khai)*:
   - `local.properties`
   - `music-c-release.jks`

### Lệnh kiểm tra môi trường Build & Test (Windows PowerShell 5.1)
```powershell
$env:JAVA_HOME = "$env:LOCALAPPDATA\Android\jdk-17"
$env:Path = "$env:JAVA_HOME\bin;$env:Path"
.\gradlew.bat testDebugUnitTest --no-daemon
```
*(Nếu JDK 17 ở máy nhà nằm ở thư mục khác như Android Studio `jbr`, đổi `JAVA_HOME` trỏ tới đó.)*

---

## 3. Kết nối Remote Trực tiếp tới TV TCL ở nhà (ADB qua Wi-Fi)

Để Antigravity trên máy tính ở nhà có thể **nhìn trực tiếp màn hình TV TCL, bấm thử phím Remote D-Pad, đo đúng thông số âm thanh đang xuất sang dàn Onkyo và cài thử APK ngay lập tức**, chỉ cần làm đúng 3 bước sau (máy tính và TV TCL cùng mạng Wi-Fi / LAN):

### Bước 1: Bật Gỡ lỗi ADB trên TV TCL (1 lần duy nhất)
1. Trên TV TCL: vào **Cài đặt (Settings) → Tùy chọn thiết bị (Device Preferences) → Giới thiệu (About)**.
2. Kéo xuống mục **Bản dựng (Build)** và bấm phím **OK liên tiếp 7 lần** cho tới khi TV báo *"Bạn đã là nhà phát triển"*.
3. Quay lại **Tùy chọn thiết bị → Tùy chọn cho nhà phát triển (Developer options)** → bật **Gỡ lỗi USB (USB debugging)** (và bật **Gỡ lỗi qua mạng / Network debugging** nếu có).
4. Xem địa chỉ IP của TV tại **Cài đặt → Mạng & Internet → Wi-Fi/Ethernet đang kết nối** (ví dụ: `192.168.1.50`).

### Bước 2: Kết nối máy tính ở nhà với TV TCL qua ADB
Mở PowerShell trên máy tính ở nhà (hoặc yêu cầu Antigravity chạy giúp):
```powershell
# Kết nối không dây tới TV TCL (thay 192.168.1.50 bằng IP thật của TV)
adb connect 192.168.1.50:5555

# Trên màn hình TV TCL sẽ hiện hộp thoại "Cho phép gỡ lỗi USB?" -> tích "Luôn cho phép từ máy tính này" rồi bấm OK!

# Kiểm tra kết nối thành công
adb devices
```

### Bước 3: Lệnh chẩn đoán Âm thanh & Giao diện thật trên TV TCL
Khi đã `adb connect` xong, Antigravity ở máy nhà có thể tự chạy các lệnh sau để đánh giá chính xác 100%:

```powershell
# 1. Xem chính xác TV TCL đang xuất âm thanh qua cổng nào (Optical / HDMI ARC / Analog / Loa TV)
adb shell dumpsys audio

# 2. Đang phát 1 bài FLAC trên Music-C TV -> soi đường truyền AudioFlinger thực tế (Sample rate, Format 16-bit/Float, Active tracks, Effects)
adb shell dumpsys media.audio_flinger

# 3. Xem ExoPlayer đang chọn FFmpeg hay MediaCodec của TV
adb logcat -d -s ExoPlayerImpl AudioTrackImpl MediaCodecAudioRenderer NextRenderersFactory

# 4. Chụp trực tiếp màn hình TV TCL (sắc nét pixel-by-pixel)
adb exec-out screencap -p > tv_screen.png

# 5. Điều khiển Remote D-Pad trực tiếp từ máy tính để test focus
adb shell input keyevent KEYCODE_DPAD_RIGHT
adb shell input keyevent KEYCODE_DPAD_CENTER

# 6. Cài nhanh APK vừa build thẳng lên TV TCL (không cần chờ OTA)
adb install -r app\build\outputs\apk\debug\app-debug.apk
```

> **Mẹo**: Trong Antigravity có sẵn sidecar **Android Device Hub** — ngay khi `adb connect` thành công, bạn có thể **chiếu trực tiếp màn hình TV TCL lên cửa sổ máy tính** và điều khiển bằng chuột/bàn phím ngay trong IDE!

---

## 4. Prompt mẫu dán cho Antigravity ở Máy tính Ở nhà

Khi mở thư mục `Music App` trong Antigravity ở nhà và đã bật ADB trên TV TCL, bạn chỉ cần gửi đúng câu này:

> *"Hãy đọc file `HANDOFF_HOME_PC.md` và `docs/ANDROID_TV_AUDIT_V180.md`. TV TCL nhà tôi có IP `<điền_IP_TV>`. Hãy kết nối ADB không dây tới TV (`adb connect <IP>:5555`), mở Music-C trên TV, chụp màn hình các trang chính (Trang chủ, Album, Đang phát, Cài đặt), đọc `dumpsys audio` và `dumpsys media.audio_flinger` lúc đang phát nhạc FLAC để đánh giá chuẩn xác nhất về chất lượng âm thanh (nối ra dàn Onkyo) và vị trí phím bấm, rồi đề xuất chốt phương án nâng cấp `v1.8.0` trước khi triển khai."*
