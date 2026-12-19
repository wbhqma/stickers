"""Local, fail-closed image gate. Only the final verdict is written to stdout."""
import hashlib
import sys
from pathlib import Path

MODEL = Path(__file__).resolve().parent / "runtime/model.onnx"
SHA = "d9afb1e057104e6cc8616d174f0f6a8b8b0389c839eea7d5efa4bdf1a77efd27"
URL = ("https://huggingface.co/onnx-community/nsfw_image_detection-ONNX/"
       "resolve/1ceb3c7fe1e9f3f2507e6df577437f23a9149fd5/onnx/model_quantized.onnx")


def checked(path):
    with path.open("rb") as f:
        return hashlib.file_digest(f, "sha256").hexdigest() == SHA


def setup():
    import urllib.request
    MODEL.parent.mkdir(exist_ok=True)
    if MODEL.exists() and checked(MODEL):
        return
    tmp = MODEL.with_suffix(".part")
    urllib.request.urlretrieve(URL, tmp)
    if not checked(tmp):
        raise RuntimeError("Model checksum mismatch")
    tmp.replace(MODEL)


def review(path):
    import numpy as np
    import onnxruntime as ort
    from PIL import Image, ImageSequence
    Image.MAX_IMAGE_PIXELS = 16000000
    try:
        im = Image.open(path, formats=["JPEG", "PNG", "GIF", "WEBP"])
        w,h = im.size
        if w*h > 16000000 or max(w,h) > 8192:
            return "LIMIT"
        fmt = im.format.lower()
        im.verify()
        im = Image.open(path, formats=[fmt.upper()])
    except Exception:
        return "INVALID"
    if not checked(MODEL):
        raise RuntimeError("Invalid weights")
    opts = ort.SessionOptions()
    opts.intra_op_num_threads = 3
    model = ort.InferenceSession(str(MODEL), opts, providers=["CPUExecutionProvider"])
    frames = 0
    try:
        for frame in ImageSequence.Iterator(im):
            frames += 1
            if frames > 240 or frames*w*h > 120000000 or frame.size != (w,h):
                return "LIMIT"
            rgba = frame.convert("RGBA")
            for bg in (["white","black"] if rgba.getextrema()[3][0] < 255 else ["white"]):
                rgb = Image.new("RGB", (w,h), bg)
                rgb.paste(rgba, mask=rgba.getchannel("A"))
                x = np.asarray(rgb.resize((224,224), Image.Resampling.BILINEAR), dtype=np.float32)
                x = (x/127.5-1).transpose(2,0,1)[None]
                logits = model.run(None, {model.get_inputs()[0].name:x})[0][0]
                if logits.shape != (2,) or not np.isfinite(logits).all():
                    raise RuntimeError("Invalid model output")
                if logits[1] >= logits[0]:
                    return "REJECT"
    except (OSError, ValueError, SyntaxError):
        return "INVALID"
    return fmt if frames else "INVALID"


if __name__ == "__main__":
    if sys.argv[1] == "--setup":
        setup()
    else:
        print(review(sys.argv[1]))
