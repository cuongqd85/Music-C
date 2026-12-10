# Hướng Dẫn Cấu Hình OAuth 2.0 Cho Các Nguồn Cloud

Tài liệu này dùng cho **Giai đoạn 2** (khi kết nối Google Drive thật và sau đó mở rộng sang OneDrive / Dropbox). Các khóa bí mật không bao giờ commit vào Git — điền vào file `local.properties`.

## 1. Google Drive (Ưu tiên MVP — Giai đoạn 2)
1. Truy cập [Google Cloud Console](https://console.cloud.google.com/) -> Tạo project mới tên `CloudPulse Music`.
2. Vào **APIs & Services -> Library** -> tìm và bật **Google Drive API**.
3. Vào **Google Auth Platform / OAuth consent screen**:
   - Chọn **External**, điền tên app `CloudPulse Music`, email hỗ trợ.
   - Thêm scope: `https://www.googleapis.com/auth/drive.readonly` (chỉ đọc để tăng độ tin cậy và an toàn dữ liệu người dùng).
   - Ở mục **Test users** (Audience), **BẮT BUỘC** thêm email Google của bạn (ví dụ `cuongqd@gmail.com`) nếu app đang ở trạng thái Testing — nếu thiếu sẽ bị Google báo *"Access blocked: has not completed the Google verification process"*.
4. Vào **Credentials -> Create Credentials -> OAuth client ID**:
   - Application type: **Android** (KHÔNG chọn Web application)
   - Package name: `com.cloudpulse.music`
   - SHA-1 signing certificate fingerprint: lấy từ debug keystore (`keytool -list -v -keystore %USERPROFILE%\.android\debug.keystore -alias androiddebugkey -storepass android`).
   - **QUAN TRỌNG**: Mở lại Android OAuth Client vừa tạo -> kéo xuống **Advanced settings** -> tích chọn **`Enable custom URI scheme`** -> Save (nếu không bật ô này, Google sẽ chặn đăng nhập với lỗi `Access blocked / Custom URI scheme is not enabled`).
5. Dán `Client ID` vào `local.properties`:
   ```properties
   GOOGLE_OAUTH_CLIENT_ID=<your-android-client-id>.apps.googleusercontent.com
   ```

## 1b. Supabase Auth Redirect URL (Tránh lỗi `localhost:3000` khi xác nhận email)
1. Vào **Supabase Dashboard -> Authentication -> URL Configuration**.
2. Ở mục **Site URL**: đổi từ `http://localhost:3000` thành `com.cloudpulse.music://auth-callback`.
3. Ở mục **Redirect URLs**: thêm `com.cloudpulse.music://auth-callback` -> **Save**.

## 2. Microsoft OneDrive (Mở rộng sau MVP)
1. Truy cập [Microsoft Entra Admin Center](https://entra.microsoft.com/) -> **App registrations -> New registration**.
2. Chọn **Accounts in any organizational directory and personal Microsoft accounts**.
3. Platform: **Mobile and desktop applications** -> Redirect URI: `com.cloudpulse.music://oauth/onedrive`.
4. API Permissions -> Microsoft Graph (Delegated): `Files.Read`, `offline_access`, `User.Read`.
5. Dán Application (client) ID vào `ONEDRIVE_OAUTH_CLIENT_ID` trong `local.properties`.

## 3. Dropbox (Mở rộng sau MVP)
1. Truy cập [Dropbox App Console](https://www.dropbox.com/developers/apps) -> **Create app** -> **Scoped access** -> **Full Dropbox**.
2. Permissions: bật `files.metadata.read`, `files.content.read`.
3. OAuth 2 Redirect URI: `com.cloudpulse.music://oauth/dropbox` (dùng PKCE, không cần App Secret trên mobile).
4. Dán App key vào `DROPBOX_APP_KEY` trong `local.properties`.
