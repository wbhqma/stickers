"""Run with python -m unittest -v test_moderation in the review environment."""
import io
import os
from pathlib import Path
import unittest

import cv2
from PIL import Image, ImageDraw, ImageFont

from moderate import exposed, review
from text_policy import blocked


FONT = next((p for p in [
    os.getenv("TEST_CJK_FONT"),
    "C:/Windows/Fonts/msyh.ttc",
    "/usr/share/fonts/opentype/noto/NotoSansCJK-Regular.ttc",
] if p and Path(p).is_file()), None)


def encoded(image, fmt="PNG", **kwargs):
    data = io.BytesIO()
    image.save(data, fmt, **kwargs)
    return data.getvalue()


def qr_image():
    pixels = cv2.QRCodeEncoder_create().encode("nothing promotional here")
    image = Image.fromarray(pixels).convert("RGB")
    return image.resize((image.width * 8, image.height * 8), Image.Resampling.NEAREST)


def gif_with_code():
    code = qr_image()
    return encoded(Image.new("RGB", code.size, "white"), "GIF",
                   save_all=True, append_images=[code], duration=[2000, 20])


def caption(text):
    font = ImageFont.truetype(FONT, 48)
    image = Image.new("RGB", (round(font.getlength(text)) + 64, 128), "white")
    ImageDraw.Draw(image).text((32, 20), text, font=font, fill="black")
    return encoded(image)


class ModerationTests(unittest.TestCase):
    def test_adult_text_and_ordinary_messages(self):
        for value in ("色情文字", "成人向 18+ 黄段子", "性感 写真 比基尼", "晚安好梦",
                      "今天贴什么", "上班摸鱼", "微信表情", "猫猫 贴贴", "给你一颗心"):
            self.assertFalse(blocked(value), value)

    def test_contacts_and_ads(self):
        for value in ("加 🐱 微 信", "ＱＱ：１２３４５６", "一三八-零零零零-零零零零",
                      "１３８ ００００ ００００", "deal@example.com", "example.com\nAlice",
                      "V\u200bx:abc_123", "群号 123456", "t.me/demo", "微信号：demo12",
                      "加\n群", "h t t p s : / / example.dev", "免费领取", "广 告",
                      "新 店 开业 全场包邮", "buy now", "扫码领福利", "成人向 限时优惠",
                      "全场五折", "example[.]com", "一口价9.9元", "满 100 减 50"):
            self.assertTrue(blocked(value), value)

    def test_exposure_policy_with_model_labels(self):
        for label in ("FEMALE_GENITALIA_EXPOSED", "MALE_GENITALIA_EXPOSED",
                      "FEMALE_BREAST_EXPOSED", "BUTTOCKS_EXPOSED", "ANUS_EXPOSED"):
            self.assertTrue(exposed([{"class": label, "score": 0.50}]))
            self.assertFalse(exposed([{"class": label, "score": 0.49}]))
        for label in ("FEMALE_BREAST_COVERED", "FEMALE_GENITALIA_COVERED",
                      "BUTTOCKS_COVERED", "MALE_BREAST_EXPOSED", "BELLY_EXPOSED"):
            self.assertFalse(exposed([{"class": label, "score": 0.99}]))

    def test_qr_in_last_frame(self):
        self.assertEqual(review(io.BytesIO(gif_with_code())), "QR")

    def test_transparent_code(self):
        code = qr_image()
        # White modules are invisible on a white background.
        white = Image.new("RGB", code.size, "white")
        white.putalpha(code.convert("L"))
        self.assertEqual(review(io.BytesIO(encoded(white))), "QR")

    @unittest.skipUnless(FONT, "set TEST_CJK_FONT for Chinese captions")
    def test_phone_split_between_frames(self):
        first = Image.open(io.BytesIO(caption("13800")))
        last = Image.open(io.BytesIO(caption("12345")))
        data = encoded(first, "GIF", save_all=True, append_images=[last], duration=500)
        self.assertEqual(review(io.BytesIO(data)), "PROMO")

    @unittest.skipUnless(FONT, "set TEST_CJK_FONT for Chinese captions")
    def test_real_ocr(self):
        for text, expected in [("限时优惠 立即购买", "PROMO"), ("加微信 demo888", "PROMO"),
                               ("成人向文字", "png"), ("今天贴什么", "png")]:
            with self.subTest(text=text):
                self.assertEqual(review(io.BytesIO(caption(text))), expected)

    def test_ordinary_samples(self):
        for path in Path("samples").glob("*.*"):
            with self.subTest(file=path.name):
                self.assertIn(review(path, "贴贴岛"), ("jpeg", "png", "webp", "gif"))


if __name__ == "__main__":
    unittest.main()
