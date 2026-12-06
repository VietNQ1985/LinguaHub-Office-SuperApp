# LinguaHub AI Interpreter (Android)

Ứng dụng Android (`com.linguahub.interpreter`) hỗ trợ **2 chế độ phiên dịch song song**:

1. **Gemini Live (Online)**: phiên dịch giọng nói 2 chiều thời gian thực Audio-to-Audio (thu 16 kHz PCM, phát 24 kHz PCM).
2. **HY-MT1.5 1.8B · 1.25-bit (Offline · ARM64 NEON)**: dịch hoàn toàn ngoại tuyến ngay trên điện thoại bằng model `AngelSlim/Hy-MT1.5-1.8B-1.25bit-GGUF` (~441 MB) qua nhân `STQ1_0` của `llama.cpp` (PR `#22836`), kết hợp nhận dạng giọng nói & đọc loa của Android (`SpeechRecognizer` + `TextToSpeech`).

## Tính năng chính
- **Hai chế độ Online / Offline linh hoạt**: chuyển đổi nhanh ngay trên thanh điều khiển chính giữa *Gemini Live* (khi cần đối thoại giọng nói siêu tự nhiên) và *Offline HY-MT* (khi đi nhà máy/công trường/nước ngoài không có mạng ổn định).
- **Nhân ARM64 NEON (`STQ1_0`)**: nén trọng số 1.25-bit giúp model chỉ chiếm ~441 MB bộ nhớ máy, tự chuẩn hóa header GGUF khi tải về.
- **Chế độ đối diện (Face-to-Face 180°)**: xoay nửa màn hình trên 180° để người ngồi đối diện đọc bản dịch trực tiếp.
- **Ưu tiên thuật ngữ ERP**: giữ chuẩn các từ như `PO`, `PR`, `UOM`, `COA`, `Sample ID`, `TAT`, `QC`, `BOM`.
- **Riêng tư & bảo mật**: khóa API Gemini được lưu mã hóa bằng **Android Keystore (`EncryptedSharedPreferences`)**; ở chế độ Offline, toàn bộ văn bản xử lý ngay trên điện thoại.

## Cài đặt & sử dụng
1. Tải file `LinguaHub-Interpreter-0.2.0.apk` từ **GitHub Releases** (tag `android-v*`) hoặc tab **Actions → Android Interpreter CI & APK**.
2. Cài file `.apk` lên điện thoại Android 64-bit (`arm64-v8a`, Android 8.0 / API 26 trở lên).
3. Mở app → bấm **⚙ Cài đặt**:
   - **Nếu dùng Online**: nhập **Khóa API Gemini** → bấm **Lưu cài đặt**.
   - **Nếu dùng Offline**: chọn **HY-MT1.5 1.25-bit (Offline · ARM NEON)** → bấm **Tải model (~441 MB)** một lần → có thể bấm **Thử dịch đo tốc độ** để kiểm tra trực tiếp tốc độ trên chip điện thoại của anh.
4. *(Lưu ý Android Speech offline)*: nếu muốn cả phần nhận dạng giọng nói hoạt động khi mất mạng hoàn toàn, vào **Cài đặt Android → Google → Giọng nói → Nhận dạng giọng nói ngoại tuyến** tải gói tiếng Việt & tiếng Anh; hoặc có thể nhập chữ trực tiếp vào ô chat ở chế độ Offline để dịch tức thì.
