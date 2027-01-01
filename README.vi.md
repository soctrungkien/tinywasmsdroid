# TinyWasmDroid

**Ứng dụng Android, ngay trong tab này.** · [Web trực tiếp](https://soctrungkien.github.io/tinywasmsdroid/) · [English (chính)](README.md) · [GitHub](https://github.com/soctrungkien/tinywasmsdroid)

TinyWasmDroid đưa runtime [Tinydroid](https://github.com/zhinea/tinydroid) lên web dưới dạng WebAssembly. Đây là dự án độc lập, không phải của tác giả Tinydroid. Mọi thứ chạy cục bộ trong tab; APK không bao giờ được tải lên.

## Bắt đầu

```bash
python3 scripts/serve.py 8080
- Bộ nhớ tạm dán/chép (clipboard): copy trong Android ghi thẳng vào clipboard máy tính; `Ctrl+V` trên web gửi chữ vào Android, đồng thời lưu ra OPFS `pastes/` và tải về máy (dán APK thì cài luôn).
# mở http://localhost:8080/
```

Trợ lý tuỳ chọn cho socket TCP/UDP thô và upload đầy đủ cho WebView (trong `dist/`, cần Python 3):

```bash
python3 tinywasm-helper.py      # Windows: py tinywasm-helper.py
curl http://127.0.0.1:8765/health
```

Hoặc tải trợ lý từ GitHub và chạy bằng **một lệnh** (không cần clone):

```bash
# Linux / macOS
curl -fsSL https://raw.githubusercontent.com/soctrungkien/tinywasmsdroid/main/helper/run-helper.sh | bash
```
```powershell
# Windows PowerShell (tự tải Python portable nếu máy chưa có)
irm https://raw.githubusercontent.com/soctrungkien/tinywasmsdroid/main/helper/run-helper.ps1 | iex
```

Trợ lý **chấp nhận mọi nguồn** (CORS allow-all, `Access-Control-Allow-Private-Network: true`), chỉ nghe `127.0.0.1` và kiểm tra `Host`. Chrome vẫn chặn trang HTTPS công khai gọi `127.0.0.1` cho tới khi bạn cho phép **Local network access** cho site (thanh địa chỉ → Cài đặt trang → Local network access → Allow); `strict-origin-when-cross-origin` chỉ là Referrer-Policy, không phải nguyên nhân chặn. Mở `http://localhost:8080` thì không cần quyền. Chỉ bật trợ lý khi bạn muốn chia sẻ mạng & Chrome của máy cho một trang web. `--allow-origin` / `--allow-any-origin` vẫn được giữ để tương thích. Không có trợ lý thì mạng HTTP/HTTPS và WebView vẫn chạy bằng JavaScript của trang (iframe Chrome), chịu quy tắc CORS của trình duyệt.

## Build trên máy khác

Một lệnh cho Windows (WSL2), Linux hoặc macOS:

```bash
python3 scripts/build.py
```

Lệnh tự tải bản Tinydroid gốc và mã nguồn OpenJDK về cache cục bộ, kiểm tra SHA-256 rồi build `dist/`. Tệp upstream không lưu trong repo và không upload lên GitHub. Chỉ đổi giao diện: `TINYWASM_SKIP_WASM=1 python3 scripts/build.py`.

Kéo script build từ GitHub về và chạy ngay trên máy mới (2 lệnh, tuỳ hệ điều hành):

```bash
# Linux / macOS
curl -fsSL https://raw.githubusercontent.com/soctrungkien/tinywasmsdroid/main/scripts/build.py | python3 -
```
```powershell
# Windows PowerShell (cần WSL2)
irm https://raw.githubusercontent.com/soctrungkien/tinywasmsdroid/main/scripts/build.py | python -
```

## Có gì

- Màn hình nhà gốc của Tinydroid, có tiếng Việt (`lang/vi.txt`, theo ngôn ngữ hệ thống; nút EN / VI).
- Mặc định màn hình dọc 720×1280, có nút xoay sang ngang 1280×720; khi về dọc, nút **Quay lại** và **Màn hình nhà** trở lại. Khi full màn có nút ẩn viền/thanh dưới, chỉ còn một mũi tên để hiện lại.
- 8 CPU ảo, 2 GB RAM, WebGPU (rơi về Canvas 2D), logcat ra F12 (`[logcat] ...`).
- Cài `.apk`, tập split rời, `.xapk`, `.apks`, `.apkm`, `.apk+`, `.zip`; gói nén tự mở và tự dọn. APK lưu theo package name (tự chuyển từ dữ liệu cũ).
- Xuất / nhập dữ liệu thành `tinywasmdroid-<YYYYMMDD-HHMMSS>.zip`.
- Hai demo gốc **Tiny Sketch** và **Pocket Notes**; hỗ trợ gõ tiếng Việt bằng UniKey.

## Giấy phép

- **Phần tự viết của TinyWasmDroid** (`site/`, `demo-apps/`, `helper/`, `scripts/`, `web/www/webhost.js`, `lang/vi.txt`, docs): **MIT, copyright (c) 2027 Hihi** — xem `LICENSE-TinyWasmDroid.txt`.
- **Runtime Tinydroid và tệp hệ thống Android**: **PolyForm Noncommercial 1.0.0** (`LICENSE`, `NOTICE`, `NOTICE-android.txt`, `openjdk-classes-src.tar.gz`), kèm quyền bổ sung cho nhà phát triển làm việc độc lập. Doanh nghiệp hoặc dùng Tinydroid như một phần của sản phẩm khác cần giấy phép trả phí từ `fadla@biome.id`. Vì vậy toàn bộ dự án không thể là MIT; chỉ phần tự viết là MIT. Giữ nguyên các tệp giấy phép khi triển khai.

Android là nhãn hiệu của Google LLC. Dự án không liên kết với Google hay tác giả Tinydroid.
