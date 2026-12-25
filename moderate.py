"""Local, fail-closed upload gate. Only a verdict goes to stdout."""
import hashlib
import sys
from functools import lru_cache
from pathlib import Path

from text_policy import blocked

EXPOSED = {
    "FEMALE_GENITALIA_EXPOSED", "MALE_GENITALIA_EXPOSED", "ANUS_EXPOSED",
    "FEMALE_BREAST_EXPOSED", "BUTTOCKS_EXPOSED",
}
MIN_EXPOSURE_SCORE = 0.5
# Weights ship inside the pinned wheels. Check them before initializing the
# runtimes: a missing or damaged model must not silently disable a check.
WEIGHTS = {
    "nudenet/320n.onnx": "c15d8273adad2d0a92f014cc69ab2d6c311a06777a55545f2c4eb46f51911f0f",
    "rapidocr/models/ch_ppocr_mobile_v2.0_cls_mobile.onnx": "e47acedf663230f8863ff1ab0e64dd2d82b838fceb5957146dab185a89d6215c",
    "rapidocr/models/PP-OCRv6_det_small.onnx": "090f04abcd9d9a7498bc4ebf677e4cb9bdce1fe4197ddb7e529f1ef44e1ff94f",
    "rapidocr/models/PP-OCRv6_rec_small.onnx": "6f327246b50388f3c176ae304bd95767ea6dc0c9ae92153ef8cbe210b3c14884",
}


def exposed(detections):
    return any(d["class"] in EXPOSED and d["score"] >= MIN_EXPOSURE_SCORE
               for d in detections)


@lru_cache(maxsize=1)
def engines():
    import cv2
    import nudenet
    import rapidocr
    import zxingcpp

    for name, expected in WEIGHTS.items():
        package, filename = name.split("/", 1)
        model = Path(sys.modules[package].__file__).parent / filename
        with model.open("rb") as stream:
            if hashlib.file_digest(stream, "sha256").hexdigest() != expected:
                raise RuntimeError("Invalid weights: " + name)
    cv2.setNumThreads(2)
    ocr = rapidocr.RapidOCR(params={
        "Global.log_level": "error",
        "Global.text_score": 0.4,
        "Det.limit_type": "max",
        "Det.limit_side_len": 1024,
        "EngineConfig.onnxruntime.intra_op_num_threads": 3,
        "EngineConfig.onnxruntime.inter_op_num_threads": 1,
    })
    return nudenet.NudeDetector(), ocr, cv2.QRCodeDetector()


def inspect_view(rgb, metadata, captions):
    import cv2
    import numpy as np
    import zxingcpp

    detector, ocr, qr = engines()
    bgr = cv2.cvtColor(np.asarray(rgb), cv2.COLOR_RGB2BGR)
    gray = cv2.cvtColor(bgr, cv2.COLOR_BGR2GRAY)
    # Block the symbol itself without opening, printing or following its content.
    codes = zxingcpp.read_barcodes(
        gray, formats=(zxingcpp.QRCode, zxingcpp.MicroQRCode, zxingcpp.RMQRCode),
        return_errors=True)
    if codes:
        return "QR"
    # Also catch a recognizable QR outline whose payload cannot be decoded.
    if max(gray.shape) > 1280:
        scale = 1280 / max(gray.shape)
        size = tuple(max(1, round(side * scale)) for side in gray.shape[::-1])
        gray = cv2.resize(gray, size, interpolation=cv2.INTER_AREA)
        # Limit padding allocated by the body detector on very wide/tall images.
        bgr = cv2.resize(bgr, size, interpolation=cv2.INTER_AREA)
    if min(gray.shape) >= 21 and qr.detect(gray)[0]:
        return "QR"
    if exposed(detector.detect(bgr)):
        return "EXPOSED"
    # Small stickers need larger lettering for the text detector.
    side = max(bgr.shape[:2])
    if side < 320:
        bgr = cv2.resize(bgr, None, fx=320 / side, fy=320 / side, interpolation=cv2.INTER_CUBIC)
    result = ocr(bgr)
    lines = result.txts or ()
    if lines:
        caption = "\n".join(lines)
        if any(blocked(line) for line in lines) or blocked(caption):
            return "PROMO"
        # A phone number or a call to action may appear in successive frames.
        if not captions or captions[-1] != caption:
            captions.append(caption)
        combined = "\n".join(captions)
        if (blocked(combined) or blocked(metadata + "\n" + combined)
                or blocked(combined + "\n" + metadata)):
            return "PROMO"
    return None


def review(path, metadata=""):
    from collections import deque
    from PIL import Image, ImageOps, ImageSequence
    if any(blocked(field) for field in metadata.splitlines()) or blocked(metadata):
        return "PROMO"
    Image.MAX_IMAGE_PIXELS = 16_000_000
    formats = ["JPEG", "PNG", "GIF", "WEBP"]
    try:
        with Image.open(path, formats=formats) as im:
            w, h = im.size
            if w*h > 16_000_000 or max(w,h) > 8192:
                return "LIMIT"
            fmt = im.format.lower()
            im.verify()
        im = Image.open(path, formats=[fmt.upper()])
    except Image.DecompressionBombError:
        return "LIMIT"
    except (OSError, ValueError, SyntaxError):
        return "INVALID"

    seen = set()
    captions = deque(maxlen=12)
    with im:
        for number, frame in enumerate(ImageSequence.Iterator(im), 1):
            if number > 240 or number*w*h > 120_000_000 or frame.size != (w,h):
                return "LIMIT"
            try:
                rgba = ImageOps.exif_transpose(frame).convert("RGBA")
            except (OSError, ValueError, SyntaxError):
                return "INVALID"
            alpha = rgba.getchannel("A")
            for bg in (("white", "black") if alpha.getextrema()[0] < 255 else ("white",)):
                rgb = Image.new("RGB", rgba.size, bg)
                rgb.paste(rgba, mask=alpha)
                key = hashlib.sha256(rgb.tobytes()).digest()
                if key in seen:
                    continue
                seen.add(key)
                reason = inspect_view(rgb, metadata, captions)
                if reason:
                    return reason
    return fmt if seen else "INVALID"


if __name__ == "__main__":
    if sys.argv[1] == "--setup":
        engines()
    elif sys.argv[1] == "--upload":
        print(review(sys.argv[2], sys.stdin.buffer.read().decode("utf-8")))
    else:
        print(review(sys.argv[1]))
