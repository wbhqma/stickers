"""Run against a local instance. Deletes only records created during this run."""
import concurrent.futures, io, json, os, secrets, urllib.request, urllib.error, urllib.parse
from PIL import Image
from test_moderation import FONT, caption, gif_with_code
from sticker_bot import StickerBot, GalleryError

base='http://127.0.0.1:'+os.getenv('PORT','8096')+'/api/'
def request(path,method='GET',body=None,headers=None):
    req=urllib.request.Request(base+path,body,headers or {},method=method)
    try:
        with urllib.request.urlopen(req,timeout=100) as r:
            return r.status,r.read()
    except urllib.error.HTTPError as e:
        return e.code,e.read()

def upload(blob, destination='stickers', **fields):
    b=secrets.token_hex(12)
    fields.setdefault('name','成人向文字')
    data=b''.join((f'--{b}\r\nContent-Disposition: form-data; name="{key}"\r\n\r\n'
                   f'{value}\r\n').encode() for key,value in fields.items())
    data+=(f'--{b}\r\nContent-Disposition: form-data; name="file"; filename="a.png"\r\n'
          'Content-Type: image/png\r\n\r\n').encode()+blob+f'\r\n--{b}--\r\n'.encode()
    return request(destination,'POST',data,{'Content-Type':'multipart/form-data; boundary='+b})

def test_bot():
    site=base.removesuffix('/api/')
    client=StickerBot(site)
    with urllib.request.urlopen(site+'/openapi.json') as r:
        spec=json.load(r)
        assert set(spec['paths']['/api/bot/stickers'])=={'get','post'}
    with urllib.request.urlopen(site+'/llms.txt') as r:
        assert r.headers.get_content_charset()=='utf-8'
        assert '公开分享' in r.read().decode()
    data=io.BytesIO()
    frames=[Image.new('RGB',(111,97),tuple(secrets.token_bytes(3))) for _ in range(2)]
    frames[0].save(data,'GIF',save_all=True,append_images=frames[1:],duration=300,loop=0)
    blob=data.getvalue()
    baseline=client.search()['total']
    assert upload(blob,'bot/stickers')[0]==400
    assert upload(blob,'bot/stickers',publish='false')[0]==400
    for image,caption_text,status in [(blob,'加微信',422),(gif_with_code(),'表情包',422),
                                     (b'not an image','表情包',400)]:
        try:
            client.publish(image,caption_text,allow_public=True)
            raise AssertionError('Bot submission should be rejected')
        except GalleryError as error:
            assert error.status==status, error
    assert client.search()['total']==baseline
    keys={}
    post=client.publish(blob,'机器人小测试',tags='委屈,小猫',bio='有点困',author='测试员',
                        allow_public=True,save_owner=keys.__setitem__)
    sid=post['id']
    try:
        assert post['created'] and keys[sid] and 'token' not in post
        assert post['imageUrl']==site+'/api/images/'+str(sid)
        assert client.image(sid)==blob
        hits=client.search('测试员 小猫 困',tags='委屈',limit=1)
        item=hits['items'][0]
        assert item['id']==sid and item['imageUrl']==post['imageUrl']
        assert item['format']=='gif' and set(item['tags'])=={'委屈','小猫'}
        assert not {'hash','owner','token'}.intersection(item)
        assert client.search('不存在的词组 测试员')['items']==[]
        assert client.search('机器人小测试',random=True)['items'][0]['id']==sid
        assert json.loads(request('stickers')[1])['items'][0]['id']==sid
        other_keys={}
        again=client.publish(blob,'重复投稿',allow_public=True,save_owner=other_keys.__setitem__)
        assert not again['created'] and again['id']==sid and not other_keys
        assert upload(blob)[0]==409
        assert client.search()['total']==baseline+1
    finally:
        assert request('stickers/'+str(sid),'DELETE',headers={'X-Owner':keys[sid]})[0]==200
    assert client.search()['total']==baseline
    print('Bot search, GIF bytes, publication consent, review, duplicates and deletion passed')

test_bot()

assert upload(b'not an image')[0]==400
assert upload(bytes(10*1024*1024+1))[0]==413
baseline=json.loads(request('stickers')[1])['total']
buf=io.BytesIO()
Image.new('RGB',(81,86),tuple(secrets.token_bytes(3))).save(buf,'PNG')
for fields in [dict(name='加 微 信'), dict(author='demo@example.com'), dict(bio='限时优惠'),
               dict(tags='加群'), dict(name='13800',author='000000')]:
    status,body=upload(buf.getvalue(),**fields)
    assert status==422 and '广告' in json.loads(body)['error'], (status,fields)
status,body=upload(gif_with_code())
assert status==422 and '二维码' in json.loads(body)['error'],status
if FONT:
    status,body=upload(caption('限时优惠 立即购买'))
    assert status==422 and '广告' in json.loads(body)['error'],status
assert json.loads(request('stickers')[1])['total']==baseline
print('Metadata, OCR (if font present), QR and rollback passed')
for fmt in ['WEBP','JPEG']:
    f=io.BytesIO()
    Image.new('RGB',(83,87),tuple(secrets.token_bytes(3))).save(f,fmt)
    blob=f.getvalue()
    with concurrent.futures.ThreadPoolExecutor(2) as pool:
        results=sorted(pool.map(upload,[blob,blob]))
    assert [r[0] for r in results]==[200,409], [r[0] for r in results]
    result=json.loads(results[0][1])
    key={'X-Owner':result['token']}
    url='stickers/'+str(result['id'])
    image='images/'+str(result['id'])
    try:
        assert request(image+'?download=true')==(200,blob)
        assert request(url,'DELETE',headers={'X-Owner':'wrong'})[0]==403
        tag='test'+''.join(secrets.choice('abcdefghijklmnopqrstuvwxyz') for _ in range(12))
        assert request(url+'/tags?tags='+tag,'PUT',headers=key)[0]==200
        assert request(url+'/tags?tags='+urllib.parse.quote('加群'),'PUT',headers=key)[0]==422
        assert request('random?tags='+tag)==(200,blob)
        data=json.loads(request('stickers?tags=missing,'+tag)[1])
        assert data['total']==1 and data['items'][0]['author']=='' and 'owner' not in data['items'][0]
        assert data['items'][0]['tags']==tag and data['items'][0]['name']=='成人向文字'
    finally:
        assert request(url,'DELETE',headers=key)[0]==200
    assert request(image)[0]==404
    print(fmt,'passed')
print('Smoke tests passed')
