# AFK Farm Helper v1.1.0 — Minecraft Fabric 26.2

Mod **client-side** cho Minecraft **26.2** (Fabric) giúp AFK farm:
- **Tự động chém (phím `K`)**: Chém mục tiêu trong tâm ngắm khi thanh hồi lực đạt **100%** (tự bỏ qua người chơi khác).
- **Tự động kéo & bắn cung (phím `L`)**: Giữ chuột phải đủ lực (**20 tick = 1 giây**) rồi nhả để bắn.
- **Tự động ngắm mục tiêu (phím `O`)**: Mặc định **CHỈ ZOMBIE**, bấm `O` để chuyển vòng tròn: `CHỈ ZOMBIE` → `TẤT CẢ QUÁI THÙ ĐỊCH` → `TẮT`.
  - Tự quét mục tiêu trong bán kính **32 block** có tầm nhìn trực tiếp (line of sight).
  - Tự bù độ rơi mũi tên theo khoảng cách và chỉ bắn khi có mục tiêu (không tốn tên bắn vào không khí).
- Đổi phím tùy thích tại **Options → Controls → AFK Farm Helper**.

## Cách lấy file `.jar` để bỏ vào thư mục `mods`

### Cách 1: Tự động build trên GitHub (Không cần cài Java/Gradle trên máy)
1. Tạo 1 repository mới trên GitHub và tải toàn bộ nội dung trong thư mục `afkfarm-fabric-26.2-v1.1.0` lên (bao gồm cả thư mục ẩn `.github/workflows/build.yml`).
2. Vào tab **Actions** → chọn **Build Fabric 26.2 Mod JAR** → chờ chạy xong.
3. Tải artifact **`afkfarm-fabric-26.2-jar`** về, giải nén lấy file `afkfarm-fabric-26.2-1.1.0.jar`.

### Cách 2: Build trên máy tính (cần JDK 25 + Gradle 9.5+)
1. Mở Terminal/PowerShell trong thư mục này và chạy `gradle build` (hoặc chép `gradlew`, `gradlew.bat`, `gradle/` từ `https://fabricmc.net/develop/template/` bản 26.2 rồi chạy `./gradlew build` / `.\gradlew.bat build`).
2. Lấy file `.jar` tại: `build/libs/afkfarm-fabric-26.2-1.1.0.jar`.

## Cài đặt vào Minecraft
1. Cài **Fabric Loader** cho Minecraft **26.2** (`0.19.5` trở lên).
2. Tải **Fabric API `0.161.2+26.2`**.
3. Chép cả **`afkfarm-fabric-26.2-1.1.0.jar`** và **`fabric-api-0.161.2+26.2.jar`** vào thư mục `.minecraft/mods`.
4. (Singleplayer) Vào **Options → Pause on Lost Focus → OFF** để treo AFK khi chuyển cửa sổ.
