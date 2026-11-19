"""Original pixel art. Run with Python + Pillow; generated PNGs are committed."""
from math import atan2, degrees, hypot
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


OUTPUT = '#e98026'
HIGHLIGHT = '#ffdc82'

for name, color, light in [('absorber', '#16b8cf', '#9af5ee'), ('exporter', OUTPUT, HIGHLIGHT)]:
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

# Recessed amber CRT, with a stepped signal trace and two bezel controls.
im = Image.new('RGB', (32, 32), DARK)
d = ImageDraw.Draw(im)
d.rectangle((1, 1, 30, 30), fill=METAL, outline=EDGE)
d.rectangle((3, 4, 28, 24), fill='#171813', outline='#89918a')
d.rectangle((5, 6, 26, 22), fill='#24291d', outline='#4d4829')
for y in range(8, 22, 4):
    d.line((6, y, 25, y), fill='#343828')
d.line([(6,16),(11,16),(13,12),(15,18),(18,10),(20,14),(25,14)], fill=OUTPUT, width=2)
d.line((6,8,14,8),fill='#677052')
d.rectangle((6,26,17,27),fill=DARK)
d.rectangle((21,26,24,27),fill=OUTPUT)
d.point((26,26),fill=HIGHLIGHT)
save(im,'block/flow_monitor_front.png')

# Guardian silhouette with raised arms, an etched brow and an exporter power cell.
im = Image.new('RGBA',(32,32))
d = ImageDraw.Draw(im)
d.polygon([(2,12),(5,11),(10,15),(12,13),(20,13),(22,15),(27,11),(30,12),(28,19),(22,22),(21,28),(18,30),(14,30),(11,28),(10,22),(4,19)],fill='#a75421',outline=DARK,width=2)
d.polygon([(4,13),(9,16),(10,19),(6,17)],fill=HIGHLIGHT)
d.polygon([(28,13),(23,16),(22,19),(26,17)],fill=HIGHLIGHT)
d.rectangle((10,3,21,15),fill=OUTPUT,outline=DARK,width=2)
d.rectangle((12,5,19,6),fill=HIGHLIGHT)
d.rectangle((12,9,14,10),fill=DARK)
d.rectangle((17,9,19,10),fill=DARK)
d.rectangle((15,10,16,13),fill=HIGHLIGHT)
d.polygon([(16,16),(21,20),(16,26),(11,20)],fill=METAL,outline=OUTPUT)
d.rectangle((15,19,17,21),fill=HIGHLIGHT)
save(im,'item/network_totem.png')

im = Image.new('RGBA',(32,32))
d = ImageDraw.Draw(im)
for x,y in [(14,5),(19,3),(24,6)]:
    d.line((x,y,x-6,y+15),fill='#c19865',width=2)
    d.polygon([(x-2,y+1),(x,y-2),(x+2,y-1),(x+1,y+3),(x-2,y+5)],fill=HIGHLIGHT,outline='#9d592e')
d.polygon([(10,10),(25,15),(18,29),(12,31),(5,27),(5,23)],fill=METAL,outline=DARK,width=2)
d.polygon([(10,10),(25,15),(24,18),(9,13)],fill=OUTPUT,outline='#683e29')
d.line((9,11,23,16),fill=HIGHLIGHT)
d.polygon([(7,20),(20,17),(19,20),(6,24)],fill='#b86730')
d.line((7,24,15,28,18,27),fill=OUTPUT,width=2)
d.rectangle((12,19,15,21),fill=HIGHLIGHT,outline='#6b4025')
save(im,'item/network_quiver.png')

# Wheel layers share the hit-test radii used by QuiverScreen (96 and 47 GUI pixels).

for layer in ['wheel', 'focus', 'equipped']:
    size = 384
    image = Image.new('RGBA', (size, size))
    pixels = image.load()
    for y in range(size):
        for x in range(size):
            dx, dy = (x + 0.5 - size / 2) / 2, (y + 0.5 - size / 2) / 2
            radius = hypot(dx, dy)
            angle = degrees(atan2(dx, -dy))
            offset = abs((angle + 22.5) % 45 - 22.5)
            if layer == 'wheel':
                if radius < 44:
                    pixels[x, y] = (14, 21, 27, 225)
                elif radius < 45:
                    pixels[x, y] = (130, 139, 142, 180)
                elif 47 <= radius < 96 and offset < 22:
                    if radius >= 94:
                        pixels[x, y] = (119, 127, 132, 218)
                    elif radius < 48:
                        pixels[x, y] = (100, 111, 116, 210)
                    else:
                        pixels[x, y] = (25, 34, 42, 214)
            elif abs(angle) < 22 and 47 <= radius < 96:
                if layer == 'focus':
                    pixels[x, y] = (255, 204, 122, 255) if radius >= 92 else (175, 94, 38, 220)
                elif layer == 'equipped' and radius < 50:
                    pixels[x, y] = (255, 211, 129, 255)
    save(image, 'gui/quiver_' + layer + '.png')
