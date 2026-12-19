"""Run against a local instance. Deletes only records created during this run."""
import concurrent.futures, io, json, os, secrets, urllib.request, urllib.error, urllib.parse
from PIL import Image

base='http://127.0.0.1:'+os.getenv('PORT','8096')+'/api/'
def request(path,method='GET',body=None,headers=None):
    req=urllib.request.Request(base+path,body,headers or {},method=method)
    try:
        with urllib.request.urlopen(req,timeout=100) as r:
            return r.status,r.read()
    except urllib.error.HTTPError as e:
        return e.code,e.read()

def upload(blob):
    b=secrets.token_hex(12)
    data=(f'--{b}\r\nContent-Disposition: form-data; name="name"\r\n\r\nsmoke\r\n'
          f'--{b}\r\nContent-Disposition: form-data; name="file"; filename="a.png"\r\n'
          'Content-Type: image/png\r\n\r\n').encode()+blob+f'\r\n--{b}--\r\n'.encode()
    return request('stickers','POST',data,{'Content-Type':'multipart/form-data; boundary='+b})

assert upload(b'not an image')[0]==400
assert upload(bytes(10*1024*1024+1))[0]==413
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
        tag=secrets.token_hex(6)
        assert request(url+'/tags?tags='+tag,'PUT',headers=key)[0]==200
        assert request('random?tags='+tag)==(200,blob)
        data=json.loads(request('stickers?tags=missing,'+tag)[1])
        assert data['total']==1 and data['items'][0]['author']=='' and 'owner' not in data['items'][0]
    finally:
        assert request(url,'DELETE',headers=key)[0]==200
    assert request(image)[0]==404
    print(fmt,'passed')
print('Smoke tests passed')
