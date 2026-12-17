# Music KTV

面向 **NAS (Docker) + 创维 Android TV (原生 APK) + 手机扫码点歌 (H5)** 的家庭自用 KTV 系统，采用 **Apple TV / Apple Music Sing** 风格毛玻璃大屏设计。

[i歌霸接入、NAS 曲库更新和接口说明](deploy/IGEBA.md)

## 核心特性

- **本地 MP3 秒变 KTV（Apple Music Sing 风格）**：自动扫描 NAS 本地 MP3/FLAC，提取封面与拼音首字母索引，自动通过 LRCLIB 补全同步歌词；TV 端呈现高斯模糊动态封面背景 + 超大号滚动高亮歌词。
- **AI 伴奏分离与轻声导唱**：独立 Python 工坊容器调用 Demucs（`--two-stems=vocals`，CPU 轻量版适配 i3-1315U + 32GB NAS），分离原唱与伴奏并永久缓存；TV 端支持**原唱 / 导唱（可调人声比例）/ 纯伴奏**零缓冲秒切。
- **在线无广告拉流补充**：手机端直接搜 B站 / YouTube，经 `yt-dlp` 拉取无贴片广告的视频流下载入库，并自动封装为双音轨 MP4，与本地 MP3 混播。
- **零门槛多端协同**：TV 端支持局域网 UDP 自动发现 NAS，右下角展示点歌二维码；手机扫码打开 `/m` 即可点歌、顶歌、切歌、调导唱，免装 App。
- **GitHub Actions 全自动构建**：推送代码或打 `v*` 标签自动发布 GHCR Docker 镜像与创维 TV 安装包（`.apk`）。

---

## 1. GitHub 自动打包（无需本机装 Go / Android Studio）

1. 在 GitHub 新建仓库（如 `music-ktv`），将本项目推送到 `main` 分支：
   ```bash
   git add .
   git commit -m "feat: initial music-ktv v1"
   git branch -M main
   git remote add origin https://github.com/<你的用户名>/music-ktv.git
   git push -u origin main
   ```
2. 推送后 Actions 会自动触发：
   - **Docker 镜像**：自动构建并推送 `ghcr.io/<你的用户名>/music-ktv-server:latest` 和 `music-ktv-worker:latest`。
   - **创维 TV APK**：直接进入 GitHub 仓库的 **Actions → Build & Release Android TV APK → Artifacts** 下载 `music-ktv-tv.apk`（若打 `git tag v1.0.0 && git push origin v1.0.0`，会自动发到 GitHub Releases）。
   - 自 v1.5.7 起，正式版使用固定签名。仓库的 Actions Secrets 需要配置 `ANDROID_KEYSTORE_BASE64`、`ANDROID_KEYSTORE_PASSWORD`、`ANDROID_KEY_ALIAS`、`ANDROID_KEY_PASSWORD`。请离线备份原始签名密钥。缺少密钥或签名指纹不匹配时，工作流会停止发布。
   - 从旧调试版迁移时，若签名不同，请先记下 NAS 地址，再卸载旧版并安装正式版。卸载会清除电视端本地设置，NAS 曲库不受影响。
   - 在电视首页选择「检查更新」。电视通过当前 NAS 主机的 Clash HTTP/Mixed 端口 `7890` 访问 GitHub Releases。请确保电视可以访问该端口。下载后会核对 SHA-256、包名、签名和版本，再由系统提示确认安装。后续同签名新版可直接覆盖。

---

## 2. NAS Docker 部署

1. 复制 `deploy/docker-compose.yml` 到 NAS，将 `GITHUB_OWNER` 改为你的 GitHub 用户名，并将 `/vol1/1000/Music` 改成你 NAS 上存放本地 MP3 的真实路径。
2. 启动服务：
   ```bash
   docker compose up -d
   ```
3. 浏览器打开 `http://<NAS_IP>:8080/admin` 查看曲库扫描状态、配置 B站 Cookie（可选，用于 1080P 拉流），或一键批量为常用 MP3 生成 AI 伴奏。

---

## 3. 创维电视安装与遥控器按键

1. 将下载的 `music-ktv-tv.apk` 拷贝到 U 盘或通过局域网安装到创维电视。
2. 打开 **Music KTV**，会自动搜索局域网内的 NAS 服务（也可手动输入 `http://<NAS_IP>:8080`）。
3. 手机扫描电视上的二维码即可点歌。

### 创维遥控器快捷键
| 按键 | 功能 |
| :--- | :--- |
| **菜单键 / 上键 / 下键** | 呼出底部毛玻璃控制栏（原/导/伴唱、重唱、切歌、二维码显隐、换 NAS） |
| **确认键** | 播放 / 暂停（控制栏收起时） |
| **右键** | 切下一首（控制栏收起时） |
| **左键** | 重唱当前歌曲（控制栏收起时） |
| **返回键** | 收起底部控制栏 |

## 本地 KTV 视频优先

Server 启动和手动扫描都会递归索引 KTV、音乐和下载目录。本地搜索优先返回 KTV 目录中的视频，其次为其他视频，再显示音频。同名版本均保留，歌手和榜单匹配也使用完整曲库。

已有部署可在 Server 的 environment 加入 `KTV_DIR=/data/ktv`，并在 Server 和 Worker 的 volumes 中分别加一行 `- /vol3/1000/Media/link/KTV:/data/ktv:ro`。保留原有音乐及下载目录。两个容器需使用一致的媒体路径，便于 Worker 读取文件。拉取新版 Server 并重新创建容器后，等待扫描完成再刷新电视曲库。新增歌曲可在管理页重新扫描。
