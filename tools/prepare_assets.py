#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""从 art/logo.png.b64 还原 Logo，生成应用内图片与各密度启动图标。

依赖：Pillow（pip install pillow）
用法：python3 tools/prepare_assets.py
"""
import base64
from pathlib import Path

from PIL import Image

ROOT = Path(__file__).resolve().parent.parent


def main() -> None:
    raw = base64.b64decode((ROOT / "art" / "logo.png.b64").read_text().strip())
    tmp = ROOT / "build" / "logo_src.png"
    tmp.parent.mkdir(parents=True, exist_ok=True)
    tmp.write_bytes(raw)

    im = Image.open(tmp).convert("RGB")

    assets = ROOT / "app" / "assets"
    assets.mkdir(parents=True, exist_ok=True)
    im.resize((384, 384), Image.LANCZOS).save(assets / "logo.png", optimize=True)

    for density, size in (
        ("mdpi", 48),
        ("hdpi", 72),
        ("xhdpi", 96),
        ("xxhdpi", 144),
        ("xxxhdpi", 192),
    ):
        out = ROOT / "app" / "res" / f"mipmap-{density}"
        out.mkdir(parents=True, exist_ok=True)
        im.resize((size, size), Image.LANCZOS).save(out / "ic_launcher.png", optimize=True)

        # 自适应图标前景：108dp 画布，主体约占 62%，居中留出安全区
        canvas_size = int(size * 2.25)
        canvas = Image.new("RGB", (canvas_size, canvas_size), (255, 255, 255))
        body = int(canvas_size * 0.62)
        canvas.paste(im.resize((body, body), Image.LANCZOS),
                     ((canvas_size - body) // 2, (canvas_size - body) // 2))
        canvas.save(out / "ic_launcher_foreground.png", optimize=True)

    print("assets prepared")


if __name__ == "__main__":
    main()