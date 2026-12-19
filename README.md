# 贴贴岛 · 表情包分享站

**🚧 正在开发和优化中**

免登录浏览、搜索和下载。分享时只需选图并取名，作者署名、简介和标签都可以留空。图片通过本地 AI 审核后才进入广场。

| 给你一颗心 | 好耶！ | 困到变形 | 眼泪止不住 |
| :---: | :---: | :---: | :---: |
| ![猫猫](samples/0.png) | ![兔子](samples/1.gif) | ![困](samples/2.png) | ![小熊](samples/3.png) |

## 已实现

- PNG、JPEG、GIF、WebP 原图预览和下载，单张最大 10 MB。逐帧解码，按实际格式保存。
- SHA-256 文件去重、数据库唯一约束。待审核文件存放在静态资源目录之外。审核失败、超时或模型不可用时不发布。
- 多选标签取并集，可结合名称、署名、简介搜索。每页 24 张，可按当前条件随机抽取。
- 上传成功后当前浏览器保存独立管理凭证，可改标签或删除自己的图。清除浏览器数据会失去管理权限。署名由上传者自填，未做身份认证。

技术栈为 Java 21、Spring Boot 4.1.2、JdbcTemplate、SQLite、原生 HTML/CSS/JS，以及 Python 3.12、Pillow、ONNX Runtime。

## Windows 快速启动

准备 JDK 21、Python 3.12，进入仓库根目录运行以下命令。首次安装需要联网。

```powershell
py -3.12 -m venv .venv
.\.venv\Scripts\python.exe -m pip install -r requirements.txt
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

[本地分类模型](https://huggingface.co/onnx-community/nsfw_image_detection-ONNX)为固定版本的量化 ONNX 权重，首次下载约 87 MB，使用 SHA-256 校验。图片不会发给外部审核服务。逐帧检查，透明图分别合成黑白背景。任一帧 NSFW 分数不低于正常分数即拒绝。每张最多 1600 万像素、任一边最多 8192 像素，动画最多 240 帧且累计不超过 1.2 亿像素。最多同时审核两张，繁忙时返回 429。

当前模型主要判断裸露与色情内容，可能误判。未对标题、署名、简介、标签和图片内文字进行语义审核，无法识别所有暴力、侵权或隐私内容。下载保留原始文件及其元数据。公网开放前计划补充举报下架、人工复核、文本审核和防滥用机制。

## 接口

| 方法与路径 | 说明 |
| --- | --- |
| GET /api/stickers?page=1&q=猫&tags=可爱,开心 | 返回 total、items、tags。加 random=true 随机返回一条 |
| GET /api/random?tags=开心 | 直接返回图片二进制，供机器人调用 |
| GET /api/images/{id}?download=true | 下载原图，省略参数可直接预览 |
| POST /api/stickers | multipart 提交 file、name，可选 author、bio、tags。返回 id 和一次性显示的 token |
| PUT /api/stickers/{id}/tags?tags=开心 | 请求头 X-Owner 填该作品的 token，留空标签可清除 |
| DELETE /api/stickers/{id} | 同样要求 X-Owner，移除记录、关联及图片 |

## 验证

`./mvnw test` 测试表结构、模拟审核拒绝后无残留、500 条内存数据库记录的分页完整性及查询耗时。启动测试实例后用已安装依赖的 Python 执行 `smoke.py`，验证伪造文件、体积限制、并发去重、下载一致性、标签、随机取图、管理权限和删除。脚本会写入并清理自己的临时图片。
