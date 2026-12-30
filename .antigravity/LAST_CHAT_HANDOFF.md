# 💬 Ngữ Cảnh Chat Gần Nhất — Music App

- **Dự án:** `Music App`
- **Tiêu đề phiên chat:** Hướng Dẫn Tính Năng App 1.7.1
- **Conversation ID:** `6fb1cbbc-aa7d-4d54-b43d-64d409d2ee3f`
- **Máy cập nhật:** `DESKTOP-8KDA9M5`
- **Cập nhật lần cuối:** `2026-12-22 16:08` (đóng gói lúc `2026-12-28 17:38:08`)
- **Số bước:** `582`
- **Workspace gốc:** `G:\My Drive\Ca nhan\Antigravaty\Music App`

---

## 1. Trích đoạn trao đổi gần nhất

### Đoạn #1
**Người dùng:**
riêng GitHub thì local.properties . Cái này bản chất là để làm gì?
ok triển khai luôn theo hướng tạo prompt đề xuất model thực hiện
như vậy đã hoàn thiện bản cập nhật giờ chỉ đẩy lên github?
hãy chạy luôn giúp luôn cho cả 2
báo lỗi nguồn phát trong khi mở trực tiếp tôi thấy vẫn bình thường? 
có
mỗi lần update đều khoảng 50mb?
ok
vẫn lỗi thông báo 401/403? hãy rà soát kỹ lại giúp tôi nguyên nhân và cách khắc phục

**AI phản hồi:**
Bản chất của **`local.properties`** là file **cấu hình cục bộ riêng cho từng máy tính**, luôn được `.gitignore` chặn lại để **không bao giờ đẩy lên GitHub công khai**.

Trong dự án **Music-C** (theo [build.gradle.kts](file:///g:/My%20Drive/Ca%20nhan/Antigravaty/Music%20App/app/build.gradle.kts#L10-L69)), file này đóng 3 vai trò chính:

1. **Chỉ đường dẫn Android SDK (`sdk.dir`)**: Cho Gradle biết bộ Android SDK nằm ở thư mục nào trên máy tính hiện tại (vì mỗi máy có tên user/ổ đĩa khác nhau).
2. **Giữ các khóa kết nối & OAuth (`SUPABASE_URL`, `SUPABASE_PUBLISHABLE_KEY`, `GOOGLE_OAUTH_CLIENT_ID`, `ONEDRIVE_OAUTH_CLIENT_ID`, `DROPBOX_APP_KEY`)**: Lúc build APK, Gradle đọc từ file này nạp vào `BuildConfig` của app mà không làm lộ key lên mã nguồn GitHub công khai.
3. **Giữ thông tin ký APK phát hành (`RELEASE_STORE_FILE`, `RELEASE_STORE_PASSWORD`, `RELEASE_KEY_ALIAS`, `RELEASE_KEY_PASSWORD`)**: Dùng file `music-c-release.jks` để ký bản Release cố định, giúp người dùng cập nhật OTA đè lên bản cũ mượt mà không mất dữ liệu.

**Tóm lại:**
- **GitHub** chỉ chứa mã nguồn sạch công khai (không có `local.properties` và `music-c-release.jks` để bảo mật).
- **Google Drive cá nhân** của bạn giữ 2 file đó để bạn đồng bộ riêng tư giữa máy này và máy ở nhà.

Nếu bạn đồng ý với phương án **tạm chỉnh `sdk.dir` sang `Mr Cuong` để build/test `v2.0.0` rồi trả lại `cuong` ngay sau khi xong**, mình sẽ bắt đầu triển khai luôn nhé!




















Đã hoàn tất code cho 2 tính năng mới (**Quét lại tất cả nguồn Cloud + Cảnh báo xóa/cập nhật link mất bài** và **AI tự rà lấy Lyric trên Android TV**), nâng cấu hình lên `v2.0.0` (`versionCode = 37`), và đang chạy `testDebugUnitTest` để kiểm tra toàn bộ mã nguồn trước khi đóng gói APK.

Gradle đang biên dịch tài nguyên và mã nguồn Kotlin (`testDebugUnitTest`), sẽ báo cáo kết quả ngay khi chạy xong.



Đã cập nhật sẵn [HUONG_DAN_SU_DUNG.md](file:///g:/My%20Drive/Ca%20nhan/Antigravaty/Music%20App/docs/HUONG_DAN_SU_DUNG.md) và [FACEBOOK_SHARE_V200.md](file:///g:/My%20Drive/Ca%20nhan/Antigravaty/Music%20App/docs/FACEBOOK_SHARE_V200.md) lên phiên bản `v2.0.0`. Hiện script đóng gói `Music-C-v2.0.0.apk` (R8 minify) đang chạy ở nền và sẽ tự động khôi phục `local.properties` về cấu hình máy ở nhà ngay khi hoàn tất.

`assembleRelease` đang tiếp tục biên dịch bản phát hành `v2.0.0`, sẽ báo cáo ngay khi đóng gói xong `Music-C-v2.0.0.apk` và khôi phục `local.properties`.

Đã hoàn tất toàn bộ kế hoạch nâng cấp **Music-C v2.0.0** (`versionCode = 37`), kiểm thử và đóng gói APK Release:

### 1. Các tính năng mới đã triển khai
- **Quét lại tất cả nguồn Cloud & Cảnh báo link mất bài / lỗi** ([LibraryRepository.kt](file:///g:/My%20Drive/Ca%20nhan/Antigravaty/Music%20App/app/src/main/kotlin/com/cloudpulse/music/data/repository/LibraryRepository.kt), [CloudPulseApp.kt](file:///g:/My%20Drive/Ca%20nhan/Antigravaty/Music%20App/app/src/main/kotlin/com/cloudpulse/music/ui/CloudPulseApp.kt)):
  - Thêm `rescanAllSavedSources(...)` và `updateSavedSourceLink(...)` giữ nguyên dữ liệu người dùng (`TrackRescanMerger`).
  - Thêm nút **Quét lại tất cả** trong tab *Nguồn Cloud* kèm tiến độ `Đang quét (X/N)`.
  - Nếu có nguồn mất hết bài (`0 bài`) hoặc lỗi tr
...(đã rút gọn)...

### Đoạn #2
**Người dùng:**
đã là bản 2.0.1. mở . File thì đúng là báo vượt qua lượt tải nhưng nghe online thì vẫn được. Có giải pháp nào khắc phục ?
Có tạo thông báo ở mức 1 và có thêm 1 lựa chọn như mức 2 (có ghi chú cách làm cảnh báo cho người dùng)
chạy xong tự động đẩy bản cập nhật lên github và đồng thời chạy tool sync anti ([Antigravity Unified Control Center v5.1.0](http://127.0.0.1:18420/)) để update sync cho anti G:\My Drive\AntigravitySync
Drive có Google hiện nay không còn nút tạo bản sao
Có cách nào khác để tải bản sao về google driver của mình hoặc tương đương để load lại trên tài khoản cá nhân?
Cách 3 hình như chậm do load 1 lúc mới báo lỗi và phải theo từng file 1. 
Tạo luôn chức năng theo cách 1 và 2 tích hợp luôn vào app được không? Và khi đã tích hợp chạy copy đc xong thì xoá luôn các folder của link cũ. Nếu được thì bổ sung thêm chức năng xoá nguồn hàng loạt và lựa chọn tick nhiều album nguồn để xoá, có lịch sử album đc trích từ nguồn nào thì xoá nguồn sẽ xoá luôn các album từ nguồn đó... Lý do nhiều khi 1 link trích ra nhiều album có khi chỉ 1, 2 bài rất bất tiện
Khi triển khai tính năng này nên chọn model nào tối ưu chất lượng và quota cho tài khoản pro. Và hãy tạo kế hoạch kèm prompt cho từng phần nếu cần

**AI phản hồi:**
Chính xác luôn rồi! Bạn đã xác định đúng 100% gốc rễ:

- **Tại sao nghe online trên web/app Google Drive vẫn được còn tải về thì báo vượt lượt tải?**  
  Google Drive đặt **hạn mức lượt tải 24h chung cho từng file công khai** (`downloadQuotaExceeded` → trả về **HTTP 403** cho mọi yêu cầu tải stream `alt=media` / `export=download`). Khi mở nghe online trên web/app Google Drive, Google phát qua máy chủ preview nội bộ (được bảo vệ bằng phiên đăng nhập trình duyệt, không mở URL trực tiếp cho app nghe nhạc ngoài).

---

### Các giải pháp khắc phục thực tế

1. **Cách nhanh nhất dùng được ngay (không cần sửa app):**
   - **Tạo bản sao (Make a copy)** thư mục/album nhạc hay nghe vào **Google Drive cá nhân của bạn** (rồi phát bản sao đó trong Music-C) — file bản sao có ID riêng thuộc sở hữu của bạn nên **không bị tính chung lượt tải** với hàng nghìn người khác đang truy cập link công khai.
   - Với các album yêu thích, bấm **Tải Offline** trong Music-C lúc chưa bị giới hạn để lưu sẵn trên máy, nghe mãi mãi không phụ thuộc quota Google Drive.

2. **Nâng cấp trong app Music-C (2 mức lựa chọn):**
   - **Mức 1 — Sửa thông báo lỗi chuẩn xác (khuyên làm ngay):** Đọc trực tiếp JSON lỗi từ Google (`httpErr.responseBody`) để khi gặp `downloadQuotaExceeded` app báo rõ *"File Google Drive tạm vượt lượt tải 24h — hãy tạo bản sao về Drive cá nhân hoặc thử lại sau"* thay vì báo nhầm *"Không có quyền (HTTP 401/403)"*.
   - **Mức 2 — Tự động vượt quota trong app (nâng cao):** Khi gặp `downloadQuotaExceeded`, app tự gọi Google Drive API `files.copy` tạo 1 bản sao tạm vào thư mục `Music-C Temp` trên Drive cá nhân của bạn để lấy ID mới phát ngay, sau đó tự xóa bản sao tạm.  
     *(Lưu ý: cách này cần đổi quyền OAuth từ `drive.readonly` sang `drive` và bạn sẽ cần đăng nhập lại Google Drive 1 lần trên app; do app đang chạy OAuth cá nhân/Test Users nên vẫn hoạt động bình thường cho tài khoản của bạn.)*

Bạn muốn mình triển khai **Mức 1** (báo lỗi đúng nguyên nhân) hay làm luôn **Mức 2** (tự động tạo bản sao tạm vượt quota Google Drive)?











Đã hoàn tất code cho cả **Mức 1** (báo chính xác lỗi Google Drive `downloadQuotaExceeded` / `cannotDownloadFile` / `401`) và **Mức 2** (tùy chọn bật **Vượt giới hạn lượt tải Google Drive** trong *Cài đặt* kèm ghi chú hướng dẫn & cảnh báo rõ ràng, mặc định tắt), đồng thời nâng lên **`v2.0.2` (`versionCode = 39`)** với cấu hình APK nhẹ chỉ giữ chip ARM. Hiện đang chạy Unit Test và đóng gói `Music-C-v2.0.2.apk` (tự khôi phục `local.properties` sau khi xong).

`testDebugUnitTest` đã pass hoàn toàn, hiện đang biên dịch và đóng gói bản Release nhẹ `Music-C-v2.0.2.apk`. Sẽ báo ngay khi hoàn tất!
Đã kiểm thử và đóng gói xong bản **`Music-C v2.0.2` (`versionCode: 39`)** (`local.properties` đã tự động khôi phục về máy ở nhà):

- **Unit Test:** `testDebugUnitTest` — `BUILD SUCCESSFUL`.
- **Dung lượng APK mới:** [Music-C-v2.0.2.apk](file:///g:/My%20Drive/Ca%20nhan/Antigravaty/Music%20App/dist/Music-C-v2.0.2.apk) chỉ còn **`29.19 MB`** *(giảm hơn 51% so với `59.86 MB` trước đây)*!
- **SHA-256:** `371f2ff5ad2708ed84f6fd25ea72460f800ae3b41324953fcb30c3db0aef05e1`
- **Các thay đổi trong `v2.0.2`:**
  1. **Mức 1:** Đọc JSON lỗi thật từ Google Dr
...(đã rút gọn)...

### Đoạn #3
**Người dùng:**
Đưa những tính năng lọc rà soát này lên trang quản lý để tiện đồng bộ tiện thao tác hơn ở trên điện thoại. 
Tôi thử 1 album chạy lệnh copy lên drive nhưng đương như không thấy kết quả. Hãy rà lại đồng thời nên khi ấn copy hiện lên folder nơi cần lưu trên drive cá nhân mong muốn, khi đã xong thì có thông báo hoặc hiện cả stutus tình trạng copy (bao nhiêu bài/tổng hoặc bao nhiêu %). Hãy tiếp tục rà soát và lên kế hoạch thực hiện nâng cấp
Ngoài ra xem bổ sung vào kế hoạch tính năng nếu có link folder mẹ có nhiều folder con mà mỗi folder chỉ 1 vài bài cho phép chỉ lấy folder mẹ làm album

Xem điều chỉnh lại và có thể sắp xếp theo nhóm link nguồn. Và cũng cập nhật cách sắp xếp theo nhóm, cho xử lý copy theo folder nguồn cho app , cũng như sau khi copy lại thì tự xoá / hỏi cho xoá các album của nguồn tránh rối
Sync lại Antigravity cho tôi xong thì tắt máy

**AI phản hồi:**
Đã triển khai xong toàn bộ code cho **`v2.1.0` (`versionCode = 40`)** (Chép server-side về Drive cá nhân + tự xóa link cũ, Xóa nguồn hàng loạt + Xóa cả nhóm theo nguồn gốc, Chọn nhiều Album kèm nút lọc nhanh `Album ≤ 2 bài`) và cập nhật sẵn [HUONG_DAN_SU_DUNG.md](file:///g:/My%20Drive/Ca%20nhan/Antigravaty/Music%20App/docs/HUONG_DAN_SU_DUNG.md).

Hiện đang chạy `testDebugUnitTest` và đóng gói `Music-C-v2.1.0.apk` (sẽ tự khôi phục `local.properties` về máy ở nhà sau khi xong). Sẽ báo ngay khi hoàn tất!

`testDebugUnitTest` và `compileReleaseKotlin` đều đã vượt qua sạch sẽ (0 lỗi), hiện đang ở bước nén R8 và đóng gói `Music-C-v2.1.0.apk`. Sẽ báo cáo ngay khi hoàn tất!

Đã đóng gói xong `Music-C-v2.1.0.apk` (`29.21 MB`) và khôi phục `local.properties` về máy ở nhà; hiện đang đẩy mã nguồn sạch lên nhánh `main` và phát hành **GitHub Release `v2.1.0`**. Sẽ báo ngay khi xong!

Đã hoàn tất trọn bộ nâng cấp, kiểm thử, đóng gói và phát hành **`Music-C v2.1.0` (`versionCode: 40`)** lên GitHub thành công (`local.properties` đã tự khôi phục về cấu hình máy ở nhà):

### 1. Tính năng mới đã tích hợp trong `v2.1.0`
- **Chép cả Album/Nguồn Google Drive về Drive cá nhân (server-side)** ([GoogleDriveProvider.kt](file:///g:/My%20Drive/Ca%20nhan/Antigravaty/Music%20App/app/src/main/kotlin/com/cloudpulse/music/cloud/GoogleDriveProvider.kt), [LibraryRepository.kt](file:///g:/My%20Drive/Ca%20nhan/Antigravaty/Music%20App/app/src/main/kotlin/com/cloudpulse/music/data/repository/LibraryRepository.kt)):
  - Nút **Chép về Drive tôi** trên từng nguồn Google Drive trong tab *Nguồn Cloud* → tạo thư mục `Music-C Personal/<Tên>` trên Google Drive cá nhân, copy toàn bộ bài hát trực tiếp trên máy chủ Google (không tốn mạng điện thoại), nạp nguồn mới và **tự động xóa nguồn/folder của link cũ**.
- **Lịch sử nguồn gốc & Xóa nguồn hàng loạt** ([CloudPulseApp.kt](file:///g:/My%20Drive/Ca%20nhan/Antigravaty/Music%20App/app/src/main/kotlin/com/cloudpulse/music/ui/CloudPulseApp.kt)):
  - Hiển thị rõ dòng `Trích từ nguồn gốc: ... (X album)` kèm nút **Xóa cả nhóm (X)** để xóa 1 phát toàn bộ Album con trích từ cùng 1 link cha.
  - Bổ sung chế độ **Chọn nhiều (tick checkbox)** + **Xóa (N)** trong tab *Nguồn Cloud*.
- **Chọn tick nhiều Album để xóa hàng loạt** ([LibraryBrowserComponents.kt](file:///g:/My%20Drive/Ca%20nhan/Antigravaty/Music%20App/app/src/main/kotlin/com/cloudpulse/music/ui/library/LibraryBrowserComponents.kt)):
  - Thêm nút **Chọn nhiều** ngay trên thanh công cụ *Thư viện → Album* kèm chip chọn nhanh **Album ≤ 2 bài** để gom và xóa các album lẻ chỉ trong 1 chạm.

### 2. Thông tin phát hành `v2.1.0`
- **Unit Test:** `testDebugUnitTest` — `BUILD SUCCESSFUL`.
- **Commit `main`:** `b46e6e052b78782cde8bac77f3caceab18a68e47` (`216` file sạch).
- **GitHub Release `v2.1.0`:** https://github.com/cuongqd85/Music-C/releases/tag/v2.1.0
- **APK (`29.21 MB`):** https://github.com/cuongqd85/Music-C/releases/download/v2.1.0/Music-C-v2.1.0.apk
- **SHA-256:** `de1d414da4cca2987d3f48a55306aa5502252dfcc0065923bac82b2d60ab735e`
- **Tài liệu đã cập nhật:** [HUONG_DAN_SU_DUNG.md](file:///g:/My%20Drive/Ca%20nhan/Antigravaty/Music%20App/docs/HUONG_DAN_SU_DUNG.md)

Bạn chỉ cần mở app trên điện thoại 
...(đã rút gọn)...

---

## 2. Tài liệu / Kế hoạch (Artifacts mới nhất)

### `v211_copy_drive_upgrade_plan.md`
# Rà soát & Kế hoạch Nâng cấp Chức năng "Chép về Drive tôi" (`v2.1.1`)

---

## 1. Kết quả rà soát nguyên nhân "chạy copy nhưng không thấy kết quả"

Qua kiểm tra [CloudPulseApp.kt](file:///g:/My%20Drive/Ca%20nhan/Antigravaty/Music%20App/app/src/main/kotlin/com/cloudpulse/music/ui/CloudPulseApp.kt#L964-L989) và [GoogleDriveProvider.kt](file:///g:/My%20Drive/Ca%20nhan/Antigravaty/Music%20App/app/src/main/kotlin/com/cloudpulse/music/cloud/GoogleDriveProvider.kt#L995-L1065), có **3 lỗi kỹ thuật & UX** trực tiếp gây ra hiện tượng trên:

1. **Lỗi `Snackbar` bị `AlertDialog` che khuất rồi biến mất cùng lúc (nguyên nhân chính):**
   - Trong `onCopySourceToPersonalDrive` (`CloudPulseApp.kt` dòng 979–986), lệnh `snackbarHostState.showSnackbar(...)` (hàm `suspend` chờ ~4 giây) nằm **trước** dòng `copyingDriveSource = null`.
   - Hệ quả: Trong suốt thời gian hiện thông báo thành công/lỗi, **hộp thoại loading `AlertDialog` vẫn che kín phía trên**; đến lúc `showSnackbar` tự đóng thì dialog cũng đóng theo — người dùng **không bao giờ kịp đọc kết quả hay lý do lỗi** (ví dụ: thiếu quyền ghi `drive`, hết hạn token `401`, hoặc chủ kho chặn copy).
2. **Thiếu tự gia hạn token `401` khi tạo thư mục / copy:**
   - Trong `GoogleDriveProvider.copyFilesToPersonalDrive`, nếu access token vừa hết hạn (`401`), hàm chưa gọi `refreshAccessTokenAfterUnauthorized(...)` để thử lại mà báo lỗi luôn.
3. **Thiếu bước chọn thư mục đích, thiếu tiến độ `%` và hộp thoại tổng kết:**
   - Chưa cho chọn thư mục lưu trên Google Drive cá nhân (đang cố định cứng vào `Music-C Personal`).
   - Chưa có thanh tiến độ `LinearProgressIndicator`, phần trăm `%`, bộ đếm `Thành công / Lỗi` theo thời gian thực và hộp thoại tổng kết sau khi xong.

---

## 2. Kế hoạch nâng cấp chi tiết (`v2.1.1` — `versionCode = 41`)

### Bước 1: Nâng cấp `GoogleDriveProvider.kt`
- Mở rộng `copyFilesToPersonalDrive(...)`:
  - Nhận thêm tham số `destinationParentFolderId: String?` và `destinationParentPath: String` (nếu để trống vẫn dùng mặc định `Music-C Personal`).
  - Bổ sung **tự động gia hạn token `401`** (`refreshAccessTokenAfterUnauthorized`) khi gọi tạo thư mục hoặc `files.copy`.
  - Bổ sung callback tiến độ giàu thông tin: `DriveCopyProgress(processed, total, succeeded, failed, currentFileName)` để hiển thị `X/N bài (XX%)` và số bài thành công / lỗi theo thời gian thực.
  - Trả về đầy đủ `firstErrorMessage` trong kết quả để hiển thị rõ nếu có bài nào bị chủ kho khóa quyền copy.

### Bước 2: Nâng cấp `LibraryRepository.kt`
- Cập nhật `copyGoogleDriveSourceToPersonalDrive(...)` nhận `destinationParentFolderId`, `destinationParentPath`, `targetAlbumName`, `deleteOldSourceAfterCopy: Boolean` (mặc định `true`), và `onProgress: suspend (DriveCopyProgress) -> Unit`.
- Trả về `CopyToPersonalDriveOutcome` kèm `destinationFolderPath`, `copiedTracksCount`, `failedTracksCount`, `firstErrorMessage`, `deletedOldSource`.

### Bước 3: Thiết kế luồng 3 hộp thoại rõ ràng trong `CloudPulseApp.kt`
1. **Hộp thoại 1 — Chọn thư mục đích trên Google Drive cá nhân (`CopyToDriveDestinationDialog`):**
   - Kiểm tra ngay tài khoản Google Drive đã đăng nhập & đã có quyền ghi (`hasWriteScopeForQuotaBypass`) hay chưa (nếu chưa có quyền ghi, hiện cảnh báo màu đỏ rõ ràng + nút hướng dẫn bật quyền & đăng nhập lại).
   - Hiển thị trình duyệt thư mục thực tế trên Google Drive cá nhân (tải từ `googleDriveProvider.listFolderChildren(...)`, có thể bấm mở thư mục con, bấm quay lại thư mục cha, hoặc chọn nhanh *"Tạo mới trong Music-C Personal"*)
...(đã rút gọn)...

### `v210_plan_and_prompts.md`
# Kế hoạch & Bộ Prompt Triển khai Music-C v2.1.0 (Tối ưu Chất lượng & Quota)

---

## 1. Khuyến nghị chọn Model tối ưu Chất lượng & Quota (Tài khoản Pro)

| Giai đoạn | Mức độ phức tạp | Model khuyên dùng | Lý do tối ưu quota |
| :--- | :--- | :--- | :--- |
| **Phần 1: Core API & Repository** (`GoogleDriveProvider`, `LibraryRepository`) | Cao (Drive API v3 `files.copy` server-side, tạo folder, Room transaction, chống xóa nhầm) | **Mức Medium** *(hoặc **Pro** nếu muốn rà kỹ edge-case)* | Xử lý tốt coroutine, OAuth scope & transaction mà ít tốn quota hơn Pro. |
| **Phần 2: Giao diện Compose** (`CloudPulseApp`, `LibraryBrowserComponents`) | Trung bình (checkbox chọn nhiều, lọc `≤ 2 bài`, dialog tiến độ/xóa) | **Mức Medium** | Viết Jetpack Compose chuẩn, ít lỗi biên dịch, tiết kiệm quota. |
| **Phần 3: Test, Build APK, Cập nhật Docs & Đẩy GitHub** | Thấp–Trung bình (chạy script Gradle/PowerShell, sửa Markdown) | **Mức Flash** *(hoặc **Medium**)* | Tác vụ chạy lệnh & tài liệu không cần suy luận sâu, tiết kiệm quota tối đa. |

> [!TIP]
> **2 mẹo giữ quota bền nhất cho tài khoản Pro:**
> 1. **Dùng `/compact`** (hoặc mở hội thoại mới) trước khi bắt đầu Phần 1, vì hội thoại hiện tại đã khá dài — giúp giảm mạnh lượng context token tiêu tốn ở mỗi lượt gọi tool.
> 2. **Chỉ định rõ đúng tên file cần đọc/sửa** trong prompt (như bộ 3 prompt bên dưới) để agent không phải quét lại cả dự án.

---

## 2. Kế hoạch kỹ thuật chia 3 phần (`v2.1.0` — `versionCode = 40`)

### Phần 1 — Backend: Copy Server-Side về Drive cá nhân & Xóa hàng loạt theo nguồn gốc
- **`GoogleDriveProvider.kt`**:
  - Thêm `createOrFindFolder(accountId, folderName, parentId)` để tạo thư mục đích `Music-C Personal/<Tên Album>` trên Drive cá nhân của người dùng.
  - Thêm `copyTracksToPersonalDriveFolder(accountId, targetFolderName, fileIds, onProgress)` gọi `POST /drive/v3/files/{fileId}/copy?supportsAllDrives=true&fields=id,name,mimeType,size` (chạy hoàn toàn trên máy chủ Google, không tốn mạng điện thoại).
  - Kiểm tra sẵn quyền ghi `hasWriteScopeForQuotaBypass(accountId)` trước khi chạy; nếu thiếu quyền, báo rõ hướng dẫn bật quyền & đăng nhập lại Google Drive.
- **`LibraryRepository.kt`**:
  - Thêm `copyGoogleDriveSourceToPersonalDrive(source, googleDriveProvider, onProgress)`: copy toàn bộ bài trong nguồn sang `Music-C Personal/<Tên>`, lưu nguồn mới từ Drive cá nhân (giữ trạng thái Yêu thích/lượt nghe qua `TrackRescanMerger`), và **chỉ tự động xóa nguồn + bài của link cũ** sau khi copy thành công ≥ 1 bài.
  - Thêm `deleteSourcesBatch(sourceIds: List<String>): Set<String>` và `deleteAlbumsBatch(albums: List<AlbumGroup>): Set<String>` (xóa nguyên tử cả bài hát, nguồn con và file Offline).
  - Thêm helper gom nhóm lịch sử nguồn gốc `groupSourcesByRootOrigin(sources: List<SavedSourceEntity>)` dựa trên `remotePath` gốc (không cần sửa schema Room DB) để biết 1 link cha đã trích ra những Album con nào.

### Phần 2 — Giao diện: Chép về Drive tôi, Xóa nguồn hàng loạt & Tick nhiều Album
- **`CloudPulseApp.kt` (Tab `Nguồn Cloud`)**:
  - Thêm nút **"Chép về Drive tôi"** trên mỗi nguồn Google Drive chia sẻ (hiện dialog tiến độ `Đang sao chép X/N bài...`, tự xóa link cũ sau khi xong).
  - Thêm chế độ **Chọn nhiều nguồn (checkbox)** + thanh công cụ **"Xóa đã chọn (N)"**.
  - Hiển thị nhãn **nguồn gốc (`Trích từ: ...`)** và nút **"Xóa cả nhóm nguồn gốc"** cho các link cha sinh ra nhiều thư mục/album con.
- **`CloudPulseApp.kt` & `LibraryBrowserComponents.kt` (Tab `Thư viện → Album`)**:
  - Thêm nút *
...(đã rút gọn)...

### `implementation_plan.md`
# Kế hoạch Triển khai Music-C v2.0.0

Tài liệu này tổng hợp kế hoạch chi tiết trước khi viết code cho bản nâng cấp **Music-C v2.0.0**, bao gồm 4 hạng mục chính theo yêu cầu của bạn.

---

## 1. Bổ sung "Quét lại tất cả nguồn Cloud" & Cảnh báo link mất bài / lỗi (Điện thoại + Core)

### Hiện trạng
- Trong [LibraryRepository.kt](file:///g:/My%20Drive/Ca%20nhan/Antigravaty/Music%20App/app/src/main/kotlin/com/cloudpulse/music/data/repository/LibraryRepository.kt) mới chỉ có `rescanSavedSource(...)` và `rescanAlbum(...)` cho từng nguồn riêng lẻ.
- Trong [CloudPulseApp.kt](file:///g:/My%20Drive/Ca%20nhan/Antigravaty/Music%20App/app/src/main/kotlin/com/cloudpulse/music/ui/CloudPulseApp.kt), chỉ nguồn dạng thư mục mới có nút **Quét lại**; chưa có thao tác quét hàng loạt và chưa có cảnh báo/xử lý khi nguồn bị mất hết bài (0 bài) hoặc link hỏng.

### Thiết kế triển khai
1. **Tầng Repository (`LibraryRepository.kt`):**
   - Thêm model kết quả quét hàng loạt:
     - `RescanAllItemResult`: lưu `source: SavedSourceEntity`, trạng thái (`OK` / `EMPTY_TRACKS` / `ERROR`), `totalTracks`, `newTracksAdded`, và thông báo lỗi rút gọn.
     - `RescanAllSummary`: tổng số nguồn đã quét, số bài mới, danh sách các nguồn khỏe và danh sách các nguồn **mất hết bài hoặc lỗi**.
   - Thêm `rescanAllSavedSources(...)`:
     - Duyệt tuần tự từng `SavedSourceEntity` đang hoạt động (tránh bị giới hạn tốc độ / rate-limit của Google Drive, MEGA, Fshare) kèm callback tiến độ `(currentIndex, totalCount, sourceName)`.
     - Giữ nguyên toàn bộ trạng thái người dùng (Yêu thích, lượt nghe, file Offline, ảnh bìa, tên đã sửa) qua `TrackRescanMerger`.
     - Phát hiện các nguồn trả về **0 bài hát** hoặc **lỗi không truy cập được** để đưa vào danh sách cảnh báo.
   - Thêm `updateSavedSourceLink(...)`:
     - Cho phép thay thế `streamUrl` mới cho một `SavedSourceEntity` bị hỏng/đổi link (hỗ trợ cả đổi tên hiển thị nếu muốn) và quét lại ngay nguồn đó.
2. **Tầng Giao diện (`CloudPulseApp.kt` — Tab `Nguồn Cloud`):**
   - Thêm nút **"Quét lại tất cả"** (kèm thanh tiến độ `Đang quét X/N: <Tên nguồn>...`) ở phần đầu danh sách Nguồn đã lưu.
   - Sau khi quét xong, nếu có nguồn mất hết bài hoặc lỗi, mở **Hộp thoại Tổng kết & Xử lý nguồn lỗi**:
     - Hiển thị rõ số nguồn ổn định, số bài mới tìm được.
     - Liệt kê từng nguồn bị **mất hết bài (0 bài)** hoặc **lỗi truy cập**, kèm 2 nút trực tiếp trên mỗi nguồn:
       - **Cập nhật link:** mở dialog nhập URL mới → gọi `updateSavedSourceLink(...)` và quét lại ngay.
       - **Xóa:** xóa nguồn hỏng khỏi thư viện (có lựa chọn giữ/xóa file Offline nếu có).
     - Thêm nút **"Xóa tất cả nguồn lỗi"** nếu có từ 2 nguồn hỏng trở lên.

---

## 2. AI tự rà lấy Lyric trên App Android TV

### Hiện trạng
- Trong [MusicCTvApp.kt](file:///g:/My%20Drive/Ca%20nhan/Antigravaty/Music%20App/app/src/main/kotlin/com/cloudpulse/music/ui/tv/MusicCTvApp.kt), khi mở màn hình `Đang phát`, app mới chỉ tự gọi `fetchAutoLyricsForCurrentTrack(forceRefresh = false)` (tìm lời nhúng / đám mây / LRCLIB).
- Nếu bài hát có tên file chưa chuẩn (`GenericTitleSkipped`) hoặc không tìm thấy trên LRCLIB (`NotFound`), app hiện dừng lại và chờ người dùng bấm nút **Nhận diện AI / Sóng âm** (`recognizeLyricsWithAiOrFingerprint()`) bằng tay.

### Thiết kế triển khai
1. **Tự động rà AI / Sóng âm cho bài đang phát trên TV (`MusicCTvApp.kt` + `PlaybackPreferences.kt`):**
   - Bổ sung tùy chọn **`autoAiLyricsOnTv`** (mặc định bật khi đã có API Key AI hoặc Audio Fingerprint) trong `PlaybackPrefere
...(đã rút gọn)...
