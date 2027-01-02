# Music-C Design System (`DESIGN.md`)

> Chuẩn hệ thống thiết kế **Audiophile Dark-Mode** cho **Music-C** (Android Mobile, Android TV 10-foot UI & Web Companion), lấy cảm hứng từ **Tidal Hi-Fi**, **Apple Music** và **Spotify** — ưu tiên độ sâu màu tối tĩnh lặng, điểm nhấn Hi-Res sắc nét, thứ bậc thị giác rõ ràng và độ tương phản đạt chuẩn WCAG AA/AAA.

---

## 1. Triết lý & Tông màu (Color Palette)

Nền tảng màu sử dụng **Obsidian Slate** (xanh đen sâu của thiết bị phòng thu) kết hợp điểm nhấn **Luminous Hi-Res Cyan** và **Studio Violet / Rose**.

| Token | Hex (Dark) | Vai trò | Tương phản trên `#090D16` |
|---|---|---|---|
| `backgroundDark` | `#090D16` | Nền chính toàn ứng dụng | — |
| `surfaceDark` | `#111726` | Thanh điều hướng, sheet, rail | — |
| `surfaceVariantDark` | `#1A2234` | Card, MiniPlayer, pill thống kê | — |
| `primaryDark` | `#4CE8FF` | CTA chính, tiến trình phát, viền focus TV, badge Lossless | ~13.4:1 (AAA) |
| `onPrimaryDark` | `#032028` | Chữ/icon trên nút `primary` | ~12.8:1 (AAA) |
| `primaryContainerDark` | `#0A3B4A` | Nền trạng thái đang phát / chip được chọn | — |
| `onPrimaryContainerDark` | `#B8F5FF` | Chữ/icon trên `primaryContainer` | ~11.2:1 (AAA) |
| `secondaryDark` | `#A78BFA` | Nhấn phụ (Playlist thông minh, thống kê ca sĩ) | ~6.9:1 (AA+) |
| `tertiaryDark` | `#FB7185` | Nút Yêu thích (❤️), cảnh báo nhẹ / cập nhật | ~6.6:1 (AA+) |
| `onBackgroundDark` / `onSurfaceDark` | `#F1F5F9` | Văn bản chính (Off-white dịu mắt) | ~17.5:1 (AAA) |
| `onSurfaceVariantDark` | `#94A3B8` | Văn bản phụ, tên ca sĩ, thời lượng | ~6.8:1 (AA+) |
| `outlineVariantDark` | `#2A364F` | Viền hairline `1.dp` tách lớp bề mặt | — |
| `amoledBackground` | `#000000` | Nền AMOLED đen thuần cho màn hình OLED | — |
| `amoledSurface` | `#090D14` | Bề mặt nổi nhẹ trên nền AMOLED | — |

---

## 2. Thứ bậc chữ (Typography Scale)

### Android Mobile (`Type.kt`)
- **Display / Headline (`headlineSmall` 24sp Bold, tracking `-0.25sp`):** Tiêu đề TopAppBar, tên bài hát trong `FullPlayerScreen`.
- **Title (`titleLarge` 20sp Bold / `titleMedium` 17sp SemiBold / `titleSmall` 15sp SemiBold):** Tiêu đề section ("Nghe gần đây", thống kê), tên bài hát trong danh sách & MiniPlayer.
- **Body (`bodyLarge` 16sp / `bodyMedium` 14sp / `bodySmall` 13sp):** Mô tả nguồn phát, tên nghệ sĩ & album.
- **Label (`labelLarge` 14sp SemiBold / `labelMedium` 12sp Medium / `labelSmall` 11.5sp Medium):** Chip EQ/Speed/Sleep, badge chất lượng âm thanh, bộ đếm thời gian (`fontFeatureSettings = "tnum"`).

### Android TV — Chuẩn 10-foot UI (`ui/tv/`)
Khoảng cách xem phòng khách 2.5–3.5m đòi hỏi kích thước chữ lớn hơn tối thiểu 30–40% so với điện thoại:
- **Tiêu đề màn hình / Hero:** `26sp – 30sp` Bold.
- **Tiêu đề section & Card:** `18sp – 22sp` Bold / SemiBold.
- **Nội dung chính, nút bấm D-pad, hàng bài hát, thanh điều hướng:** **`≥ 18sp`** (dùng `18sp – 20sp` làm chuẩn cơ sở).
- **Karaoke Lyrics:** dòng thường `21sp – 26sp`, dòng đang hát `28sp – 36sp` ExtraBold.

---

## 3. Khoảng cách, Bo góc & Vùng chạm (Spacing, Shape & Touch Targets)

- **Lưới cơ sở:** `4dp` / `8dp`. Padding chuẩn màn hình điện thoại `16dp` (`24dp` cho `FullPlayerScreen`).
- **Bo góc:**
  - Card / Panel lớn: `16dp – 24dp`
  - Hàng bài hát / Pill thống kê: `14dp`
  - Ảnh bìa nhỏ (`42dp – 48dp`): `10dp`; Ảnh bìa lớn FullPlayer: `24dp`
  - Nút hành động / Chip: `12dp` hoặc `999dp` (pill)
- **Vùng chạm (Touch Targets):**
  - Mọi nút điều khiển tương tác trên điện thoại (`IconButton`, `FilledIconButton`, nút Tim ❤️, Play/Pause, Next/Prev) đạt tối thiểu **`48dp × 48dp`** (nút Play chính `68dp × 68dp`).
  - Nút hành động ở `HomeTab` có `heightIn(min = 48.dp)`.

---

## 4. Quy chuẩn Android TV 10-foot UI (`ui/tv/`)

1. **Vùng an toàn Overscan 5%:**
   - Khung nội dung TV bảo đảm lề an toàn tối thiểu **`48dp` cạnh phải**, **`28dp` cạnh trên & dưới**, và **`88dp` lề trái** (tránh thanh `TvOverlayNavigationRail` đặt cách mép trái `24dp`–`28dp`).
   - Chế độ Karaoke toàn màn hình giữ lề an toàn `48dp` ngang × `28dp` dọc.
2. **Viền Focus D-pad sáng rõ, không giật lag:**
   - Sử dụng `graphicsLayer` scale (`1.03f – 1.045f`, `80ms`), **không dùng `Modifier.shadow`** động để giữ 60fps trên chip TV Box phổ thông.
   - Viền focus **`3.dp`** màu sáng nổi bật (`#7CF3FF` / `Color.White` trên nút primary) kèm nền nổi sáng rõ khi có focus.
3. **Zero Root Recomposition:** Luồng `positionMsFlow` chỉ collect tại leaf component (`TvLeafSeekBar`, `TvMiniPlayerLeafProgress`, `TvCleanKaraokeLyricsPane`).

---

## 5. Modern Web Guidance (`web-companion/index.html`)

- Khai báo `color-scheme: dark` trên `:root` để trình duyệt đồng bộ thanh cuộn, control gốc và nền tối tức thì.
- Đồng bộ biến màu CSS (`--bg: #090D16`, `--surface: #111726`, `--surface-elevated: #1A2234`, `--primary: #4CE8FF`, `--text: #F1F5F9`, `--muted: #94A3B8`).
- Hỗ trợ `:focus-visible` rõ nét (`2.5px solid var(--primary)` + `outline-offset: 3px`) cho điều hướng bàn phím/TV browser.
- Responsive `clamp()` typography, `min-height: 100dvh`, vùng bấm tối thiểu `48px` và `@media (prefers-reduced-motion: reduce)`.
