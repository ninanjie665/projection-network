"""Original pixel art. Run with Python + Pillow; generated PNGs are committed."""
from pathlib import Path
from PIL import Image, ImageDraw

ROOT = Path(__file__).resolve().parent.parent / 'src/main/resources/assets/projection_network/textures'
METAL = '#263440'
EDGE = '#526673'
DARK = '#0d1722'


def save(image, path):
    target = ROOT / path
    target.parent.mkdir(parents=True, exist_ok=True)
    image.save(target)


for name, color, light in [('absorber', '#16b8cf', '#9af5ee'), ('exporter', '#e98026', '#ffdc82')]:
    for face in ['front', 'side', 'top']:
        im = Image.new('RGB', (32, 32), METAL)
        d = ImageDraw.Draw(im)
        d.rectangle((0, 0, 31, 31), outline=DARK, width=2)
        d.line((2, 29, 2, 2, 29, 2), fill=EDGE, width=1)
        d.line((3, 30, 30, 30, 30, 3), fill='#18232e', width=2)
        for x, y in [(4, 4), (26, 4), (4, 26), (26, 26)]:
            d.rectangle((x, y, x+1, y+1), fill='#9aaab3')
        if face == 'front':
            d.rectangle((6, 6, 25, 25), fill=DARK, outline=EDGE)
            d.rectangle((8, 8, 23, 23), outline=color, width=2)
            if name == 'absorber':
                for yy in [12, 16, 20]:
                    d.line((11, yy, 20, yy), fill='#397c8f')
                d.polygon([(3, 13), (7, 16), (3, 19)], fill=light)
                d.polygon([(28, 13), (24, 16), (28, 19)], fill=light)
                d.rectangle((14, 14, 17, 17), fill=light)
            else:
                d.polygon([(11, 13), (16, 13), (16, 10), (22, 16), (16, 22), (16, 18), (11, 18)], fill=light)
            d.line((9, 27, 22, 27), fill=color)
        elif face == 'side':
            for yy in range(9, 24, 4):
                d.rectangle((8, yy, 22, yy+1), fill=DARK)
                d.line((8, yy+2, 22, yy+2), fill=EDGE)
            d.line((4, 9, 4, 22, 6, 24, 6, 27, 13, 27), fill=color)
            d.rectangle((24, 8, 26, 11), fill=light)
        else:
            d.polygon([(10, 7), (21, 7), (25, 11), (25, 21), (21, 25), (10, 25), (6, 21), (6, 11)], fill=DARK, outline=EDGE)
            d.rectangle((10, 11, 21, 20), outline=color, width=2)
            d.line((13, 14, 18, 14, 18, 17, 13, 17), fill=light)
            d.line((15, 3, 15, 6), fill=color)
            d.line((15, 26, 15, 29), fill=color)
        save(im, 'block/%s_%s.png' % (name, face))

im = Image.new('RGBA', (32, 32))
d = ImageDraw.Draw(im)
d.polygon([(10, 2), (21, 2), (29, 10), (29, 21), (21, 29), (10, 29), (2, 21), (2, 10)], fill=DARK, outline='#859ca9', width=2)
d.polygon([(11, 5), (20, 5), (26, 11), (26, 20), (20, 26), (11, 26), (5, 20), (5, 11)], fill=METAL, outline='#21a6c4', width=2)
d.polygon([(15, 8), (23, 15), (15, 23), (8, 15)], fill='#076885', outline='#71ebef', width=2)
d.polygon([(15, 11), (19, 15), (15, 19), (12, 15)], fill='#d7ffff')
for box in [(12, 3, 18, 4), (12, 27, 18, 28), (3, 12, 4, 18), (27, 12, 28, 18)]:
    d.rectangle(box, fill='#a2ebed')
save(im, 'item/network_core.png')
