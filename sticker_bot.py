"""Standard-library client for a bot's trusted attachment handler (Python 3.10+)."""
import json
import secrets
from urllib.error import HTTPError
from urllib.parse import urlencode
from urllib.request import Request, urlopen


class GalleryError(Exception):
    def __init__(self, status, message):
        super().__init__(message)
        self.status = status


class StickerBot:
    def __init__(self, site="http://127.0.0.1:8096"):
        # The bot operator sets the site, never a chat participant or a model.
        self.site = site.rstrip("/")

    def _request(self, path, *, body=None, headers=None, binary=False):
        req = Request(self.site + path, data=body, headers=headers or {})
        try:
            with urlopen(req, timeout=110) as response:
                if binary:
                    return response.read()
                return json.load(response), response.headers.get("X-Owner")
        except HTTPError as exc:
            with exc:
                try:
                    reason = json.load(exc).get("error") or exc.reason
                except (ValueError, AttributeError):
                    reason = exc.reason
                raise GalleryError(exc.code, reason) from None

    def _links(self, item):
        for key in ("imageUrl", "downloadUrl"):
            item[key] = self.site + item[key]
        return item

    def search(self, q="", *, tags="", limit=8, page=1, random=False, sort="latest"):
        """Return model-friendly metadata with absolute links, no private keys."""
        query = urlencode(dict(q=q, tags=tags, limit=limit, page=page,
                               random=str(random).lower(), sort=sort))
        result, _ = self._request("/api/bot/stickers?" + query)
        for item in result["items"]:
            self._links(item)
        return result

    def image(self, sticker_id):
        """Return the original bytes, including animation. Does not count as a download."""
        return self._request(f"/api/images/{int(sticker_id)}", binary=True)

    def publish(self, image, name, *, allow_public=False, author="", bio="", tags="", save_owner=None):
        """Call only from a trusted bot event after the sender opts in to public sharing.

        The adapter supplies image bytes. Do not accept a file path or URL from a prompt.
        save_owner(id, token) lets the integration store management keys outside chat.
        """
        if allow_public is not True:
            raise ValueError("需要用户同意公开分享")
        if not isinstance(image, bytes) or not 0 < len(image) <= 10 * 1024 * 1024:
            raise ValueError("请传入不超过 10 MB 的图片字节")
        boundary = secrets.token_hex(24)
        fields = dict(name=name, author=author, bio=bio, tags=tags, publish="true")
        form = b"".join((f'--{boundary}\r\nContent-Disposition: form-data; name="{key}"'
                        f'\r\n\r\n{value}\r\n').encode("utf-8") for key, value in fields.items())
        form += (f'--{boundary}\r\nContent-Disposition: form-data; name="file"; filename="sticker"'
                 '\r\nContent-Type: application/octet-stream\r\n\r\n').encode()
        form += image + f'\r\n--{boundary}--\r\n'.encode()
        reply, owner = self._request("/api/bot/stickers", body=form, headers={
            "Content-Type": "multipart/form-data; boundary=" + boundary})
        if owner and save_owner:
            save_owner(reply["id"], owner)
        return self._links(reply)


if __name__ == "__main__":
    import argparse
    parser = argparse.ArgumentParser(description="在贴贴岛搜索表情包")
    parser.add_argument("query", nargs="?", default="")
    parser.add_argument("--site", default="http://127.0.0.1:8096")
    parser.add_argument("--limit", type=int, default=4)
    args = parser.parse_args()
    print(json.dumps(StickerBot(args.site).search(args.query, limit=args.limit),
                     ensure_ascii=False, indent=2))
