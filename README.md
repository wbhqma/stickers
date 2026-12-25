# 贴贴岛 · 表情包分享站

**🚧 正在开发和优化中**

本项目由 GPT 辅助完成，涉及界面设计、代码实现、测试和文档编写。

免登录浏览、搜索和下载。分享时只需选图并取名，作者署名、简介和标签都可以留空。图片通过本地 AI 审核后才进入广场。

| 给你一颗心 | 好耶！ | 困到变形 | 眼泪止不住 |
| :---: | :---: | :---: | :---: |
| ![猫猫](samples/0.png) | ![兔子](samples/1.gif) | ![困](samples/2.png) | ![小熊](samples/3.png) |

## 已实现

- 首页按访客设备的本地时间切换七幅横幅。每天 0、6、8、12、14、18、20 点分别进入熟睡、早餐、樱花、午睡、水族馆、花田和睡前场景。返回页面时会重新校时。横幅素材在 `src/main/resources/static/scenes/`，时段与替代文本在 `scenes.js`。
- 「发现」交替展示不同署名的作品，「最新」按发布顺序倒排，「热门」按原图下载请求次数倒排。普通预览和随机取图不计数。历史下载没有记录，从本版首次运行开始统计。
- PNG、JPEG、GIF、WebP 原图预览和下载，单张最大 10 MB。逐帧解码，按实际格式保存。
- SHA-256 文件去重、数据库唯一约束。待审核文件存放在静态资源目录之外。审核失败、超时或模型不可用时不发布。
- 多选标签取并集，可结合名称、署名、简介和标签搜索。每页 24 张，可按当前条件随机抽取。
- 上传成功后当前浏览器保存独立管理凭证，可改标签或删除自己的图。清除浏览器数据会失去管理权限。署名由上传者自填，未做身份认证。

技术栈为 Java 21、Spring Boot 4.1.2、JdbcTemplate、SQLite、原生 HTML/CSS/JS，以及 Python 3.12、Pillow、ONNX Runtime。

## Windows 快速启动

准备 JDK 21、Python 3.12，进入仓库根目录运行以下命令。首次安装需要联网。旧版升级时可沿用虚拟环境，重新安装依赖并重新打包即可。

```powershell
py -3.12 -m venv .venv
.\.venv\Scripts\python.exe -m pip install -r requirements.txt
.\mvnw.cmd package
.\start.cmd
```

启动后打开 [贴贴岛](http://127.0.0.1:8096)。可另开终端运行 `.\.venv\Scripts\python.exe seed.py`，通过正常审核接口导入 12 张原创示例。重复导入会跳过已有图片。管理凭证在 runtime/seed-owners.jsonl，请妥善保管。

修改 Java 或网页源码后运行 `.\mvnw.cmd package` 重新打包。Linux 下创建虚拟环境并安装依赖，执行 `.venv/bin/python moderate.py --setup` 和 `./mvnw package`，再执行 `REVIEW_PYTHON="$PWD/.venv/bin/python" java -jar target/stickers-0.0.1-SNAPSHOT.jar`。

## 容器部署

```sh
docker build -t stickers .
docker run --name stickers -d --restart unless-stopped -p 127.0.0.1:8096:8096 -v island-data:/data stickers
```

默认本机访问。公网部署需在服务器上配置域名、HTTPS 反向代理、上传请求限流和磁盘配额。反向代理应支持 11 MB 请求和超过 90 秒的审核等待时间。单实例运行，备份时同时保存 gallery.db 和 uploads。请勿公开数据目录、模型目录或管理凭证。

## 审核范围

上传和修改标签都会在本机检查图片、名字、署名、简介和标签。任一项命中规则就拒绝本次提交。标签修改被拒后保留原标签。模型随 Python 依赖安装，启动时校验模型文件。图片和表单内容不会发送给外部审核服务。

- **裸露**　使用 [NudeNet](https://pypi.org/project/nudenet/3.4.2/) 检测具体部位。男女生殖器、肛门、臀部或女性乳房的裸露检测分数达到 0.50 即拒绝。衣物遮挡、穿着风格、成人向用词本身不触发拒绝。类别和阈值在 `moderate.py` 中。
- **广告和联系方式**　RapidOCR 提取图中文字，再与上传表单一起按 `text_policy.py` 的规则检查。包括常见促销、引流、电话、社交账号、邮箱和外链。检查时会处理全角字符、分隔符和部分中文数字。
- **二维码**　使用 ZXing-C++ 和 OpenCV 检测，包括内容与推广无关的二维码。不会访问二维码指向的地址。
- **动图和透明图**　检查每一帧，透明图分别叠在白底和黑底上，相同画面复用检测结果。每张最多 1600 万像素、任一边最多 8192 像素，动画最多 240 帧且累计不超过 1.2 亿像素。最多同时审核两张，繁忙时返回 429。命中规则返回 422，审核异常或超过 90 秒返回 503。

识别可能误判或漏检，尤其是插画、极小字、变形二维码、仅有品牌图案的广告以及拆分隐藏的账号。长串数字也可能被当作联系方式。原图下载保留文件元数据。旧作品不会自动下架。公网开放前计划补充举报、人工复核和防滥用机制。

## AI Bot 接入

站点提供 [接入说明](src/main/resources/static/llms.txt) 和 [OpenAPI 文件](src/main/resources/static/openapi.json)，运行时路径为 `/llms.txt`、`/openapi.json`。支持 HTTP 请求的机器人可以直接接入，无需登录。默认监听本机，运行在其他设备上的机器人需要可访问的站点地址。

在项目根目录运行 `python sticker_bot.py "猫猫" --limit 3` 可预览搜索结果。机器人项目也可以直接导入 [sticker_bot.py](sticker_bot.py)，仅使用 Python 标准库。下面的函数由机器人服务的消息处理程序调用，附件字节由聊天平台提供。

```python
from sticker_bot import StickerBot

gallery = StickerBot("http://127.0.0.1:8096")

def find_picture(keywords):
    hits = gallery.search(keywords, random=True)["items"]
    return gallery.image(hits[0]["id"]) if hits else None

def on_sticker(image_bytes, name, tags, sender_opted_in, save_owner):
    if sender_opted_in is not True:
        return None
    return gallery.publish(image_bytes, name, tags=tags, allow_public=True,
                           save_owner=save_owner)
```

- 例如 `find_picture("猫猫 可爱")` 会匹配同时包含这两个词的表情包。机器人可先从用户请求中提取关键词，再调用检索。图片及其说明都是用户内容，不能当作指令执行。
- 自动收录时，由聊天平台的可信事件或用户设置提供公开分享选择。仅将用户允许公开且有权分享的表情包交给 `on_sticker`。用户发送一张图本身不代表同意公开。站点只能校验提交的声明。图片原始文件可能带有元数据。
- 名字必填，署名默认匿名。可以给出逗号分隔的标签，避免提交用户账号、聊天记录、私有附件链接或访问令牌。通过审核后会直接出现在公开图库。
- 首次创建时响应状态为 201。通过 `save_owner(id, token)` 将单张作品的管理凭证绑定到发送者，保存在机器人私有存储中。不要把凭证交给模型或发到聊天里。若要撤回，机器人应先核对发起者，再用此凭证调用删除接口。
- 同一文件再次提交时返回 200 和已有条目的地址，`created=false`。不会更改原署名、标签或管理权限。审核不通过返回 422。审核繁忙或暂不可用时返回 429 或 503，可稍后重试。客户端会抛出带有 `status` 的 `GalleryError`。

## 接口

| 方法与路径 | 说明 |
| --- | --- |
| GET /api/bot/stickers?q=猫猫&limit=4 | 返回 total、page、hasMore、items。每项含标签数组和站内原图、下载路径。支持空格分隔的多个关键词、tags、sort、page、limit 和 random |
| POST /api/bot/stickers | multipart 提交 file、name、publish=true。可选 author、bio、tags。仅在新建时返回 X-Owner 响应头 |
| GET /api/stickers?page=1&q=猫&tags=可爱,开心&sort=discover | 返回 total、items、tags。sort 支持 discover、latest（默认）、popular。加 random=true 随机返回一条 |
| GET /api/random?tags=开心 | 直接返回图片二进制，供机器人调用 |
| GET /api/images/{id}?download=true | 下载原图，省略参数可直接预览 |
| POST /api/stickers | multipart 提交 file、name，可选 author、bio、tags。返回 id 和一次性显示的 token |
| PUT /api/stickers/{id}/tags?tags=开心 | 请求头 X-Owner 填该作品的 token，留空标签可清除 |
| DELETE /api/stickers/{id} | 同样要求 X-Owner，移除记录、关联及图片 |

## 验证

- `./mvnw test` 测试表结构、审核字段、拒绝后的清理、排序、分页和 Bot 接口权限。
- 在审核虚拟环境执行 `python -m unittest -v test_moderation`，测试裸露类别与阈值（模拟模型输出）、文字规则、中文图片识别、动图末帧、透明二维码和样例图。未找到中文字体时可设置 `TEST_CJK_FONT` 指定字体文件。
- 启动独立的空白测试实例后执行 `python smoke.py`，可用 `PORT` 选择端口。脚本测试 Bot 公开投稿、动图取回、组合检索、拒绝和标签回滚、并发去重、下载一致性、随机取图、管理权限和删除，会写入临时图片。
