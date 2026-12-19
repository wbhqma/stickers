"""Optional gallery examples, using the same moderated upload endpoint."""
import os, urllib.request, urllib.error, uuid
from pathlib import Path
names = ['给你一颗心','好耶！','困到变形','眼泪止不住','啊？','气鼓鼓','今天也要开心','委屈巴巴','先睡了','贴贴一下','你再说一遍','我超凶']
tags = ['可爱 猫猫','开心 兔子','摸鱼 晚安','委屈','疑问','生气 猫猫','开心','委屈 兔子','晚安','可爱','疑问','生气']
for i in reversed(range(len(names))):
    f=next(Path('samples').glob(f'{i}.*'))
    boundary=uuid.uuid4().hex
    def field(name):
        return ('--'+boundary+'\r\nContent-Disposition: form-data; name="'+name+'"').encode()
    data=b''.join(field(k)+b'\r\n\r\n'+v.encode()+b'\r\n' for k,v in dict(name=names[i],tags=tags[i],author='贴贴岛').items())
    data+=field('file')+b'; filename="image"\r\nContent-Type: application/octet-stream\r\n\r\n'+f.read_bytes()+b'\r\n--'+boundary.encode()+b'--\r\n'
    req=urllib.request.Request('http://127.0.0.1:'+os.getenv('PORT','8096')+'/api/stickers',data,{'Content-Type':'multipart/form-data; boundary='+boundary})
    try:
        with urllib.request.urlopen(req,timeout=100) as r:
            Path('runtime').mkdir(exist_ok=True)
            with open('runtime/seed-owners.jsonl','ab') as log:log.write(r.read()+b'\n')
            print(i,r.status)
    except urllib.error.HTTPError as e:
        print(i,e.code,e.read().decode())
        if e.code!=409:raise
