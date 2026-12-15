# Music KTV 接入 i歌霸

## 两份数据库

| 文件 | 用途 | 不更新时的影响 |
| --- | --- | --- |
| igeba_catalog.db | 保存歌曲编号、名称、歌手、拼音、歌单和榜单。在线搜索 i歌霸 时由 NAS 查这份 SQLite 数据库。 | 新歌或新榜单可能搜不到，已入库媒体仍可播放。 |
| singer_portraits.db | 按歌手名查头像 URL。缺失时尝试曲库内的歌手图。 | 部分头像过期或缺失，不影响下载地址解析。 |

歌号是字符串，例如 00502291。库里的 filename 不是可播放链接。两个文件都不存视频、账号或会员权限。音乐服务读目录，下载后的 MKV 单独保存在 downloads/igeba/歌曲编号/ 下。

## 直接同步 i歌霸在线曲库

已有 igeba_catalog.db 时，优先使用此方式。把 deploy 目录放在 NAS 上，在该目录运行以下命令。需要 Python 3.9+，在虚拟环境中安装拼音依赖即可。

```sh
python3 -m venv .venv
.venv/bin/python -m pip install 'pypinyin>=0.50,<1'
.venv/bin/python sync_igeba.py
.venv/bin/python sync_igeba.py --apply --restart
```

默认使用 /vol1/1000/Docker/music-ktv/data/catalog，也可通过 --dir 指定目录。无参数时仅检查各语种计数。--apply 完整拉取歌曲、歌手、歌单和排行榜，在临时副本上重建索引。--restart 仅在实际替换后调用 docker restart music-ktv-server，运行账户需要相应权限。手工重启可省略此选项。此过程不改动歌手头像库、下载目录或用户点唱记录。

如需定期更新，在 NAS 计划任务中选择每周一次的空闲时段，执行下行命令，将路径改为实际源码目录。避免并发运行。全量同步会请求约两百页，目录有变化时重启会短暂中断播放。

```sh
cd /vol1/1000/Docker/music-ktv/deploy && .venv/bin/python sync_igeba.py --apply --restart
```

目录接口使用 HTTP，仅请求公开元数据，不发送账号或密码。检查分页数量、重复编号、语种首条及计数、SQLite 完整性和关键表行数。若表行数下降超过 10%，中止替换。个别歌单多报一首时核对旧库和变更后的分页，无法确认则停止。旧文件留在 catalog/backups 下，按需清理备份。上游下架或未返回的编号可能从新目录消失。已下载文件仍可从本地曲库点唱。

## 从麦动快照初始化或恢复

在 NAS 源码目录的 deploy 下使用 Python 3.9+。默认目录为 /vol1/1000/Docker/music-ktv/data/catalog，可用 --dir 修改。服务保持只读挂载。

```sh
python3 update_catalog.py
```

与麦动一致就不用操作。脚本检查 [麦动仓库](https://gitee.com/yangyachao-X/maidong-ktv) 的 feature/igeba-media 分支内置文件，不依赖 i歌霸账号。它跟随仓库发布节奏，不直接向 i歌霸同步最新曲目。若有更新，在无人点唱时执行以下命令。

```sh
python3 update_catalog.py --apply && docker restart music-ktv-server
```

脚本校验 Git 文件哈希、SQLite 完整性、表字段及快照日期。变更前将旧文件复制到 catalog/backups/时间戳/，再按文件原子替换。回滚时停止 server，将对应备份复制回 catalog，然后启动 server。服务只在启动时打开数据库。不需要重新下载已有 MV。不要把自动更新任务指向不受信任的仓库。

## 部署本地构建

将完整源码复制到 NAS，进入 deploy 目录。确认 docker-compose.yml 中的数据目录与当前部署一致，尤其是 data/db、downloads、cache、catalog。覆盖文件 compose.igeba.yml 使用本地构建的镜像。若现有 NAS 不使用 /dev/dri，请沿用现有设备映射。请勿直接用未包含改动的远端 latest 镜像测试。

在 NAS 私有的 deploy/.env 设置 IGEBA_ACCOUNT 和 IGEBA_PASSWORD，限制文件权限为 600。账号只交给 Worker。不要提交 .env 或公开 docker compose config 的输出。未配置账号也可离线搜索。默认登录用 HTTPS，不会自动降级。参考项目使用 HTTP，若显式设置 IGEBA_ALLOW_HTTP=1，密码与会话会以明文传输，有泄漏风险，建议保持默认。只使用自己有权下载的内容，勿将点歌服务开放到公网。

```sh
docker compose -f docker-compose.yml -f compose.igeba.yml up -d --build
```

打开手机 /m/ → 在线 → i歌霸，也可在榜单直接选 i歌霸点唱。电视端的新入口需要重新构建安装 android-tv。未更新电视时可先用手机发起点唱。歌曲入库后沿用现有房间队列，空闲时开始播放，否则排队。Worker 保留 MKV，检测到至少两条音轨时按第一轨原唱、第二轨伴奏处理，不另跑 Demucs。单轨文件不保证有独立伴奏。首次下载失败时查看任务提示。HTTP 403 可能意味着上游协议、连接方式或权限不匹配。

## NAS 接口

下面的请求发给本机 Music KTV 服务。JSON 请求使用 Content-Type application/json。不要把上游 Cookie 或密码交给手机和电视。

| 方法和路径 | 请求或响应 |
| --- | --- |
| GET /api/online/search?source=igeba&q=晴天 | items 包含 id、title、uploader、duration、url、source。最多 50 条。 |
| POST /api/online/download | `{"source":"igeba","url":"igeba:00502291","auto_queue":true}`。使用搜索结果原样返回的 url。202 表示已提交。 |
| GET /api/tasks | 查询任务状态及完成后的 song_id。 |
| GET /api/room | 查看 current、queue、is_playing。 |
| GET /api/media/{song_id} | 播放 NAS 本地媒体，可发送 Range 请求。这里使用入库 ID。 |
| POST /api/room/queue | `{"song_id":"入库ID","play_now":false}`。auto_queue 已开启时不用重复调用。 |
| POST /api/room/control | action 支持 toggle_play、next、replay、seek、audio_mode、vocal_volume、master_volume。例如 `{"action":"audio_mode","audio_mode":"accompaniment"}`。 |

Worker 使用 DO_LOGIN 建立会话，再用 GET_SONGADDR 解析歌曲。仅接受 Rights.Code 为 0 或 1 且有有效地址的响应。特定空地址或过期情况按当前任务歌号通知 NOTIFY_MYORDER 并有限重试。分段请求检查 206、Content-Range、MKV 头及音视频轨，完成后才写入正式文件。上游接口可能随服务变动。
