from aiohttp import web
import imageio_ffmpeg, subprocess
subprocess.run([imageio_ffmpeg.get_ffmpeg_exe(),'-loglevel','error','-y','-f','lavfi','-i','color=c=0x532252:s=640x360:r=15','-f','lavfi','-i','anullsrc','-t','50','-c:v','libx264','-pix_fmt','yuv420p','-c:a','aac','-movflags','faststart','/tmp/test.mp4'],check=True)
sockets=set()
artists='周杰伦 田馥甄 林俊杰 陈奕迅 刘德华 王菲 梁静茹 邓紫棋 五月天 孙燕姿 许嵩 张学友'.split()
titles='晴天 小幸运 江南 十年 中国人 红豆 勇气 光年之外 温柔 遇见 断桥残雪 吻别'.split()
charts='飙升榜 新歌榜 热歌榜 华语榜 情歌对唱榜 影视金曲榜 经典老歌榜 粤语金曲榜 全民必唱榜 怀旧金曲榜'.split()
tracks='晴天 七里香 稻香 青花瓷 简单爱 夜曲 龙卷风 搁浅 珊瑚海 安静 东风破 花海'.split()
async def serve(r):
    p=r.path
    if p=='/ws':
        w=web.WebSocketResponse()
        await w.prepare(r)
        sockets.add(w)
        async for msg in w: pass
        sockets.discard(w)
        return w
    if p=='/api/room/queue':
        for w in sockets.copy():
            if not w.closed: await w.send_json(dict(type='room_state',data=dict(is_playing=True,current=dict(queue_id='t1',song=dict(id='0',title='晴天',artist='周杰伦',media_type='video')))))
        return web.json_response({})
    if p.startswith('/api/media/'):return web.FileResponse('/tmp/test.mp4')
    items=[]
    if p=='/api/songs':
        items=[dict(id=str(i),title=t,artist=artists[i%12],media_type='video' if i<12 else 'audio',source='local_ktv' if i<12 else 'local',language='国语',initials='QT' if i%12==0 else '') for i,t in enumerate(titles*2)]
    if p.endswith('/singers'):
        items=[dict(number=str(i),name=a,song_count=12 if r.query else 2) for i,a in enumerate(artists)]
    if p.endswith('/playlists'):
        items=[dict(number=str(i),name=a,package_type=4,song_count=12,description='精选 KTV 歌曲') for i,a in enumerate(charts)]
    if '/playlists/' in p or '/singers/' in p:
        solo='/singers/' in p
        items=[dict(number=str(i),title=t,artist=artists[0 if solo else i],language='国语',local_song_id=str(i) if i%3==0 else '',local_media_type='video') for i,t in enumerate(tracks if solo else titles)]
    if '/online/search' in p:items=[dict(id='0',title='晴天',uploader='周杰伦',source='igeba',url='igeba:001')]
    return web.json_response(dict(items=items,total=len(items)))
app=web.Application()
app.router.add_route('*','/{all:.*}',serve)
web.run_app(app,port=8800)
