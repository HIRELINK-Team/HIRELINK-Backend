"""Generate fictional academic fixtures; never reads or copies a user document.

Usage: python generate_academic.py /path/to/korean-font.ttf
The resulting PDFs contain only a raster page, so tests exercise real OCR.
"""
import sys
from pathlib import Path
from PIL import Image, ImageDraw, ImageFont

out = Path(__file__).parent
font_path = sys.argv[1]


def page(title):
    image = Image.new("RGB", (2000, 2800), "white")
    draw = ImageDraw.Draw(image)
    draw.rectangle((60, 60, 1940, 2740), outline="black", width=2)
    draw.text((600, 170), title, font=ImageFont.truetype(font_path, 65), fill="black")
    draw.text((100, 2630), "SYNTHETIC TEST DOCUMENT - NOT A REAL CERTIFICATE",
              font=ImageFont.truetype(font_path, 30), fill="black")
    return image, draw


def text(draw, xy, value, size=36):
    draw.text(xy, value, font=ImageFont.truetype(font_path, size), fill="black")


image, draw = page("재 학 증 명 서")
text(draw, (110, 360), "가상대학교", 48)
text(draw, (600, 360), "EXAMPLE UNIVERSITY", 48)
text(draw, (110, 440), "주소: 예시시 예시로 1")
text(draw, (350, 820), "학 년 : 3", 48)
text(draw, (350, 980), "위 학생은 현재 재학 중임을 증명합니다.", 42)
text(draw, (480, 2100), "가 상 대 학 교 총 장", 60)
image.save(out / "enrollment-synthetic.pdf", "PDF", resolution=170)
image.close()

image, draw = page("성 적 증 명 서")
for x in (100, 700, 1300, 1900):
    draw.line((x, 600, x, 2450), fill="black", width=2)
for x, terms in ((125, [("2024-1학기", "2.70"), ("2024-2학기", "2.80")]),
                 (725, [("2025-1학기", "3.21")])):
    for index, (term, gpa) in enumerate(terms):
        y = 680 + index * 660
        text(draw, (x + 60, y), "[" + term + "]", 38)
        for row in range(4):
            text(draw, (x + 5, y + 100 + row * 80), f"예시 과목 {row+1}     3.0    A", 32)
        text(draw, (x + 30, y + 480), "평점평균 : " + gpa, 38)
text(draw, (750, 1900), "총평점평균 : 3.99 / 4.50", 34)
text(draw, (1340, 2100), "가상대학교 총장", 38)
image.save(out / "transcript-columns-synthetic.pdf", "PDF", resolution=170)
image.close()
