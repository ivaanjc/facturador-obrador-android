#!/usr/bin/env python3
"""Genera el icono del repositorio y el QR de instalación.

Se ejecuta en GitHub Actions para no tener que guardar imágenes binarias
en el repositorio. Requiere: pip install "qrcode[pil]"
"""
from pathlib import Path

import qrcode
from PIL import Image, ImageDraw, ImageFont

ROOT = Path(__file__).resolve().parent.parent
REPO_URL = (
    "https://ivaanjc.github.io/facturador-obrador-android/repo"
    "?fingerprint=2469FA61D0A6F8C92A434A6352513131820AEE4055F367FF155658898317D626"
)


def font(size, bold=True):
    name = "DejaVuSans-Bold.ttf" if bold else "DejaVuSans.ttf"
    for base in ("/usr/share/fonts/truetype/dejavu", "/usr/share/fonts"):
        path = Path(base) / name
        if path.exists():
            return ImageFont.truetype(str(path), size)
    return ImageFont.load_default()


def make_icon(path):
    img = Image.new("RGB", (512, 512), (23, 37, 42))
    d = ImageDraw.Draw(img)
    d.rounded_rectangle([126, 64, 386, 448], radius=28, fill=(255, 247, 237))
    for x in range(146, 367, 44):
        d.polygon([(x, 448), (x + 22, 424), (x + 44, 448)], fill=(255, 247, 237))
    d.rounded_rectangle([166, 116, 346, 150], radius=12, fill=(43, 122, 120))
    d.rounded_rectangle([166, 182, 346, 208], radius=10, fill=(120, 150, 150))
    d.rounded_rectangle([166, 232, 286, 258], radius=10, fill=(120, 150, 150))
    d.rounded_rectangle([286, 300, 346, 360], radius=12, fill=(232, 131, 58))
    d.text((256, 392), "B", font=font(92), fill=(43, 122, 120), anchor="mm")
    path.parent.mkdir(parents=True, exist_ok=True)
    img.save(path)


def make_qr(path):
    qr = qrcode.QRCode(border=2, box_size=12)
    qr.add_data(REPO_URL)
    qr.make(fit=True)
    qr_img = qr.make_image(fill_color=(23, 37, 42), back_color="white").convert("RGB")
    qr_img = qr_img.resize((620, 620))
    card = Image.new("RGB", (900, 1080), (255, 247, 237))
    d = ImageDraw.Draw(card)
    d.rounded_rectangle([40, 40, 860, 1040], radius=36, fill=(255, 255, 255),
                        outline=(232, 221, 208), width=3)
    d.text((450, 105), "Obrador Belis", font=font(54), fill=(23, 37, 42), anchor="mm")
    d.text((450, 165), "Repositorio F-Droid privado", font=font(32, False),
           fill=(43, 122, 120), anchor="mm")
    card.paste(qr_img, (140, 215))
    d.text((450, 885), "Escanea con F-Droid para añadir el repositorio",
           font=font(30), fill=(38, 50, 56), anchor="mm")
    d.text((450, 940), "e instalar Facturador Obrador",
           font=font(30), fill=(38, 50, 56), anchor="mm")
    path.parent.mkdir(parents=True, exist_ok=True)
    card.save(path)


if __name__ == "__main__":
    make_icon(ROOT / "fdroid" / "icons" / "icon.png")
    make_icon(ROOT / "site" / "icono.png")
    make_qr(ROOT / "site" / "qr.png")
    print("Icono y QR generados")
