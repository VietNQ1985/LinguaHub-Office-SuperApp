# LinguaHub AI Interpreter (Android)

Ứng dụng Android độc lập (`com.linguahub.interpreter`) dùng **Gemini Live API (Audio-to-Audio thời gian thực)** để phiên dịch giao tiếp 2 chiều **Việt ↔ Anh** trực tiếp bằng giọng nói.

## Tính năng chính
- **Phiên dịch giọng nói thời gian thực (Gemini Live API)**: thu âm 16 kHz PCM (có bật sẵn khử vọng AEC & lọc ồn phần cứng) và phát giọng đọc AI tự nhiên 24 kHz ngay lập tức.
- **Hai chế độ micro**: *Rảnh tay (Tự nghe)* hoặc *Giữ để nói (Push-to-Talk)*, kèm tùy chọn tự tắt mic khi AI đang phát loa để tránh dội âm.
- **Chế độ đối diện (Face-to-Face 180°)**: xoay nửa màn hình trên 180° để người ngồi đối diện đọc bản dịch trực tiếp.
- **Riêng tư & bảo mật**: khóa API Gemini được lưu mã hóa bằng **Android Keystore (`EncryptedSharedPreferences`)** ngay trên máy; hội thoại chỉ lưu tạm trong RAM và tự ngắt micro khi thoát nền.

## Cài đặt & sử dụng
1. Tải file `LinguaHub-Interpreter-debug.apk` từ **GitHub Releases** (tag `android-v*`) hoặc tab **Actions → Android Interpreter CI**.
2. Cài file `.apk` lên điện thoại Android (Android 8.0 / API 26 trở lên).
3. Mở app → bấm biểu tượng **⚙ Cài đặt** → nhập **Khóa API Gemini** (lấy tại Google AI Studio) → bấm **Lưu cài đặt**.
4. Bấm nút **Micro** và nói tiếng Việt hoặc tiếng Anh để phiên dịch trực tiếp.
