# 米家风 STM32 智能家居控制 App（GitHub Actions 一键出 APK）

零本地 Android Studio 依赖，上传到 GitHub 后自动云端编译生成可安装的 `app-debug.apk`。

## 3 步出包步骤

1. 在 GitHub 新建一个仓库（Public 或 Private 均可）。
2. 把本压缩包解压后的**全部文件（注意包含隐藏目录 `.github/workflows/build.yml`）**推送或上传到仓库根目录。
3. 打开仓库顶部 **Actions** 标签页 → 等待 `Build SmartHome MiStyle APK` 跑完（约 1~2 分钟变绿）→ 点进去在底部 **Artifacts** 下载 `SmartHome-MiStyle-APK`，解压出 `app-debug.apk` 发到安卓手机安装即可。

## 使用说明
- 手机先连接板子热点 `ESP826_15`（密码 `0123456789`），如提示无互联网请点“保持连接”。
- 打开「米家 · 智控」App，会自动直连 Wi-Fi 网卡下的 `192.168.4.1:5000`（即使开着 4G/5G 流量也不会走错网卡），并自动拉取 `STAT` 同步全部状态。
