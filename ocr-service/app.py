import io
import os
import gc
from threading import Lock

# Limit CPU thread oversubscription on small containers (HF/demo VMs).
os.environ.setdefault("OMP_NUM_THREADS", "2")
os.environ.setdefault("OPENBLAS_NUM_THREADS", "2")
os.environ.setdefault("MKL_NUM_THREADS", "2")
os.environ.setdefault("NUMEXPR_NUM_THREADS", "2")

import numpy as np
from fastapi import FastAPI, File, UploadFile
from PIL import Image
from rapidocr_onnxruntime import RapidOCR
from starlette.concurrency import run_in_threadpool

app = FastAPI(title="OCR Service (PaddleOCR ONNX)")

_engine = RapidOCR()
_engine_lock = Lock()
# Smaller images OCR much faster on CPU with little accuracy loss for invoices.
MAX_IMAGE_SIDE = int(os.getenv("OCR_MAX_IMAGE_SIDE", "1600"))


@app.get("/health")
def health():
    return {"status": "ok", "engine": "rapidocr-paddleonnx"}


def _box_metrics(box):
    xs = [float(p[0]) for p in box]
    ys = [float(p[1]) for p in box]
    return min(xs), min(ys), max(xs), max(ys)


def _reconstruct_text(items):
    """Reconstruct text using box positions to preserve line breaks and word gaps."""
    parsed = []
    for item in (items or []):
        try:
            box = item[0]
            text = str(item[1]).strip() if item[1] is not None else ""
            conf = float(item[2]) if item[2] is not None else 0.0
            if not text:
                continue
            x1, y1, x2, y2 = _box_metrics(box)
            parsed.append({
                "text": text,
                "confidence": conf,
                "box": box,
                "x1": x1, "y1": y1, "x2": x2, "y2": y2,
                "h": max(1.0, y2 - y1),
                "yc": (y1 + y2) / 2.0,
            })
        except Exception:
            continue

    if not parsed:
        return "", [], []

    # sort top-to-bottom, then left-to-right
    parsed.sort(key=lambda p: (p["yc"], p["x1"]))

    # group into lines by vertical overlap / center distance
    lines = []
    for p in parsed:
        placed = False
        for line in lines:
            line_h = sum(x["h"] for x in line) / len(line)
            # same line if vertical centers are close
            if abs(p["yc"] - (sum(x["yc"] for x in line) / len(line))) <= max(10.0, line_h * 0.6):
                line.append(p)
                placed = True
                break
        if not placed:
            lines.append([p])

    # sort lines by top position
    lines.sort(key=lambda line: min(x["y1"] for x in line))

    out_lines = []
    line_items = []
    confs = []
    for line in lines:
        line.sort(key=lambda p: p["x1"])
        pieces = []
        prev = None
        for p in line:
            txt = p["text"]
            if prev is None:
                pieces.append(txt)
            else:
                gap = p["x1"] - prev["x2"]
                prev_char_w = max(4.0, (prev["x2"] - prev["x1"]) / max(1, len(prev["text"])))
                # insert space when there's a visible horizontal gap between boxes
                if gap > prev_char_w * 0.35:
                    pieces.append(" ")
                # if boxes touch/overlap but previous doesn't end with space, keep words readable
                elif not pieces[-1].endswith(" ") and not txt.startswith(" "):
                    # no gap; keep as-is
                    pass
                pieces.append(txt)
            prev = p
            confs.append(p["confidence"])
            line_items.append({"text": p["text"], "confidence": p["confidence"], "box": p["box"]})
        line_text = "".join(pieces).strip()
        if line_text:
            out_lines.append(line_text)

    return "\n".join(out_lines), line_items, confs


def _run_ocr(image):
    # RapidOCR is synchronous and CPU-heavy. Keep it off the ASGI event loop so
    # Render's /health probes can be served while a page is being recognized.
    with _engine_lock:
        return _engine(image)


@app.post("/ocr")
async def ocr_image(file: UploadFile = File(...)):
    content = await file.read()
    with Image.open(io.BytesIO(content)) as source:
        image = source.convert("RGB")
    image.thumbnail((MAX_IMAGE_SIDE, MAX_IMAGE_SIDE), Image.Resampling.LANCZOS)
    img = np.asarray(image, dtype=np.uint8)

    result, elapse = await run_in_threadpool(_run_ocr, img)
    del img
    image.close()
    gc.collect()
    text, lines, confs = _reconstruct_text(result)

    avg_conf = (sum(confs) / len(confs) * 100.0) if confs else 0.0
    return {
        "text": text,
        "confidence": round(avg_conf, 2),
        "lineCount": len(lines),
        "engine": "rapidocr-paddleonnx",
    }
