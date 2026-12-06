# LinguaHub AI Interpreter (Android)

Ứng dụng Android (`com.linguahub.interpreter`, v0.3.0) hỗ trợ **3 chế độ phiên dịch linh hoạt** cho cả giao tiếp trực tiếp khi mất mạng lẫn đối thoại AI trực tuyến:

1. **Offline Siêu Nhanh (~0.1–0.3s · Google ML Kit · Mặc định)**: dịch hội thoại tức thì 100% ngoại tuyến cho **Việt ↔ Anh ↔ Indonesia** (~30 MB/ngôn ngữ), kết hợp nhận dạng giọng nói & đọc loa của Android (`SpeechRecognizer` + `TextToSpeech`) để giao tiếp qua lại ngay cả khi mất mạng hoàn toàn.
2. **Offline AI HY-MT1.5 1.8B · 1.25-bit (ARM64 NEON · đã tối ưu)**: dịch ngoại tuyến bằng LLM `AngelSlim/Hy-MT1.5-1.8B-1.25bit-GGUF` (~441 MB) qua nhân `STQ1_0` của `llama.cpp` (PR `#22836`, tắt OpenMP nghẽn luồng, giảm `n_ctx = 512`, chỉ nạp từ điển ERP theo ngữ cảnh câu).
3. **Gemini Live (Online)**: phiên dịch giọng nói 2 chiều thời gian thực Audio-to-Audio (thu 16 kHz PCM, phát 24 kHz PCM).

## Tính năng chính
- **Hai tầng Offline + Online**: chuyển đổi nhanh ngay trên thanh điều khiển chính giữa *Offline Nhanh* (ưu tiên tốc độ hội thoại), *Offline HY-MT* (dịch câu phức tạp), và *Online Live* (Gemini Live).
- **Nhân ARM64 NEON (`STQ1_0`)**: nén trọng số 1.25-bit giúp model chỉ chiếm ~441 MB bộ nhớ máy, tự chuẩn hóa header GGUF khi tải về.
- **Chế độ đối diện (Face-to-Face 180°)**: xoay nửa màn hình trên 180° để người ngồi đối diện đọc bản dịch trực tiếp.
- **Ưu tiên thuật ngữ ERP**: tự động giữ chuẩn các từ như `PO`, `PR`, `UOM`, `COA`, `Sample ID`, `TAT`, `QC`, `BOM` khi câu nói có nhắc tới (không làm chậm các câu giao tiếp thông thường).
- **Riêng tư & bảo mật**: khóa API Gemini được lưu mã hóa bằng **Android Keystore (`EncryptedSharedPreferences`)**; ở các chế độ Offline, toàn bộ văn bản xử lý ngay trên điện thoại.

## Cài đặt & sử dụng
1. Tải file `LinguaHub-Interpreter-0.3.0.apk` từ **GitHub Releases** (tag `android-v*`) hoặc tab **Actions → Android Interpreter CI & APK**.
2. Cài file `.apk` lên điện thoại Android 64-bit (`arm64-v8a`, Android 8.0 / API 26 trở lên).
3. Mở app (mặc định ở chế độ **Offline Nhanh**):
   - **Nếu dùng Offline Siêu Nhanh**: bấm **Tải gói Offline Nhanh (~60 MB)** một lần khi còn Wi-Fi/4G để tải đủ tiếng Việt, Anh, Indonesia; sau đó dùng 100% không cần mạng ở tốc độ ~0.1–0.3 giây/câu.
   - **Nếu dùng Offline AI HY-MT1.5**: chọn *Offline HY-MT* trong **⚙ Cài đặt** → **Tải model (~441 MB)** một lần → bấm **Thử dịch đo tốc độ** để kiểm tra trực tiếp trên máy.
   - **Nếu dùng Online**: chọn *Online Live* → nhập **Khóa API Gemini** → **Lưu cài đặt**.
4. *(Lưu ý Android Speech offline)*: nếu muốn cả phần nhận dạng giọng nói hoạt động khi mất mạng hoàn toàn, vào **Cài đặt Android → Google → Giọng nói → Nhận dạng giọng nói ngoại tuyến** tải gói tiếng Việt & tiếng Anh; hoặc có thể nhập chữ trực tiếp vào ô chat ở chế độ Offline để dịch tức thì.
