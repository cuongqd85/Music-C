# Báo cáo Rà soát Tổng thể & Đề xuất Nâng cấp Music-C cho Android TV (`v1.8.0`)

> Tài liệu này được lưu đồng bộ trong dự án để mở trực tiếp trên máy tính ở nhà và kết hợp đánh giá thực tế qua kết nối ADB Remote tới TV TCL.

## 1. Gốc rễ vấn đề Âm thanh trên Android TV (`v1.7.1`)

1. **`MusicPlaybackService.kt` (`EXTENSION_RENDERER_MODE_ON`)**: Đang ưu tiên `MediaCodec` mặc định của chip TV trước, chỉ rơi sang FFmpeg khi định dạng không được TV hỗ trợ → nhạc FLAC/MP3/AAC thông thường **chưa qua FFmpeg Hi-Res** mà vẫn qua bộ giải mã cắt bit / DRC của TV TCL.
2. **`DefaultAudioSink.Builder(context).setEnableFloatOutput(true)`**: Ép cứng 32-bit Float PCM trên TV MediaTek/TCL dễ khiến AudioFlinger phải convert lại qua software mixer 16-bit/48kHz, suy hao gain và mất Direct PCM qua HDMI/Optical.
3. **`AudioDspEngine.kt` (`android.media.audiofx.DynamicsProcessing`)**: Trên Android TV, hiệu ứng hệ thống `audiofx` thường bị TV HAL bỏ qua trên cổng Optical/HDMI ARC hoặc làm tiếng đục/nhỏ đi.
4. **EQ chưa tách riêng theo thiết bị & thiếu Audio Signal Path**: Cấu hình EQ từ Điện thoại đồng bộ sang dễ lệch với loa TV / dàn Onkyo; chưa có màn hình hiển thị Signal Path thực tế (`Codec → Decoder → PCM → Output`).

### Đề xuất nâng cấp Âm thanh Hi-Fi (`v1.8.0`)
- Chuyển ưu tiên giải mã trên TV sang **`EXTENSION_RENDERER_MODE_PREFER`** (FFmpeg Hi-Res) + cho phép chuyển đổi trong Cài đặt.
- Bổ sung **`HiFiSoftwareEqAudioProcessor`** (DSP phần mềm 64-bit double Biquad 10-band EQ + Preamp + Bass/Treble + True-Peak Soft Limiter chạy trực tiếp trong Media3 `DefaultAudioSink` trước khi ra `AudioTrack`, hoạt động chuẩn trên mọi cổng TV/Optical/HDMI/Analog/USB DAC).
- Cung cấp **3 Chế độ Xuất Âm thanh** để so sánh trực tiếp bằng tai trên TV + dàn Onkyo:
  1. `Pure Direct PCM` (Int 16/24-bit sạch, tắt hoàn toàn DSP hệ thống)
  2. `Hi-Res 32-bit Float PCM`
  3. `Hi-Fi Software DSP (64-bit EQ + Preamp)`
- Tách trạng thái EQ của TV độc lập với Điện thoại + hiển thị **Audio Signal Path** trực tiếp.

---

## 2. Hoàn thiện Chuyển phiên Google Drive (Điện thoại → TV)

- Đã có sẵn trong `v1.7.1`: Chuyển phiên Google Drive mã hóa đầu cuối E2E (`PBKDF2-SHA256 + AES-256-GCM`) qua mã ghép đôi 8 ký tự (`TvPairingCrypto.kt`, `TvPairingManager.kt`, `GoogleDriveProvider.kt`).
- Cần nâng cấp thêm trong `v1.8.0`:
  1. Sửa trạng thái `includeDriveSession` trong `LinkTvPairingDialog` (`CloudSyncSettingsCard.kt`) tự cập nhật khi vừa hoàn tất đăng nhập Google Drive Chrome.
  2. Thêm nút **1 chạm "🔑 Cấp / Gia hạn Google Drive cho TV"** ngay trong `TvRemoteControlDialog` (không cần nhập lại mã 8 ký tự sau khi đã liên kết 1 lần).
  3. Ghi chú rõ trên `TvPairingDialog` sự khác nhau giữa quét QR (Web Companion) và nhập mã trong App Điện thoại (có gửi kèm Google Drive).

---

## 3. Đại tu Giao diện, Phím bấm Remote & Tính năng Android TV (`v1.8.0`)

1. **Sidebar trái dạng Overlay nổi** (không co ép/đẩy giật màn hình `Đang phát` khi vô tình bấm phím Trái).
2. **Bố cục phím bấm `TvPlayerScreen` chuẩn 10-foot TV**:
   - Focus mặc định ngay vào nút **Phát / Tạm dừng** ở trung tâm.
   - **Thanh tiến độ `TvSeekBar` focus được**: bấm `← / →` trên Remote để tua nhanh ±10s (bỏ 2 nút `-10s` / `+10s` thừa).
   - Hàng 1 chỉ **3 nút Transport lớn** (`Trước` — `Phát/Tạm dừng` — `Tiếp`); hàng 2 gọn **5 nút công cụ rõ chữ** (`♥ Yêu thích`, `⇄ Trộn/Lặp`, `🎚 Âm thanh & EQ`, `🌙 Hẹn giờ`, `➕ Thêm Playlist`).
   - Hỗ trợ phím cứng **`CH+ / CH-`** (`KEYCODE_CHANNEL_UP` / `KEYCODE_CHANNEL_DOWN`) trên Remote TCL để chuyển Bài tiếp / Bài trước.
   - Bổ sung chế độ **⛶ Toàn màn hình Karaoke / Phòng khách** (ẩn toàn bộ nút & sidebar, chữ Karaoke 30–34sp) và nút **Nhận diện lại AI / Sóng âm** luôn sẵn sàng trên thanh công cụ lời.
3. **Màn hình Cài đặt 2 cột Master–Detail (`TvSettingsScreen`)**:
   - Cột trái 5 danh mục (`Âm thanh Hi-Fi & EQ`, `Google Drive`, `Tài khoản & Đồng bộ`, `Giao diện & Lyrics`, `Cập nhật OTA`) — bấm 1–4 nhịp là tới ngay, chỉnh được **Preamp / Bass / Treble** trực tiếp trên TV.
4. **Màn hình Tìm kiếm TV (`TvSearchScreen`)**:
   - Hỗ trợ **Tìm bằng giọng nói Google Assistant trên Remote TCL** (`ACTION_RECOGNIZE_SPEECH`) + lọc nhanh `Tất cả / Album / Bài hát / Lossless`.
5. **Sửa lỗi & tinh gọn**:
   - Sửa lỗi Handoff "Tiếp tục nghe" trong `MusicCTvApp.kt` (gọi `playTracksAtPosition(..., candidate.resumePositionMs)` thay vì phát lại từ `00:00`).
   - Thêm sắp xếp/lọc Album trong `TvAlbumsGridScreen`.
   - Tinh gọn MiniPlayer cạnh dưới thành 1 thẻ focus duy nhất tránh bẫy focus D-Pad.
