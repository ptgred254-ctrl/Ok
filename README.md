# Plus One — Build APK trực tiếp trên điện thoại bằng GitHub Actions

## Cách build ra file `.apk` trên điện thoại (không cần máy tính)
1. Giải nén tệp ZIP này (giữ nguyên thư mục ẩn `.github/workflows/build-apk.yml`).
2. Tạo một repository mới trên GitHub và tải toàn bộ các tệp/thư mục lên nhánh `main` (hoặc push lên GitHub).
3. Mở tab **Actions** trên GitHub → chọn workflow **Build Plus One APK** (tự động chạy khi có commit, hoặc bấm **Run workflow**).
4. Chờ khoảng 3–4 phút cho đến khi hiện dấu tích xanh, kéo xuống mục **Artifacts** và bấm tải **Plus-One-APK** (`app-debug.apk`) về máy để cài đặt.
