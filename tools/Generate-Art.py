"""Generate the mod's pixel textures with Pillow. Run from any directory."""
from math import atan2, degrees, hypot
from pathlib import Path
from PIL import Image, ImageDraw

ROOT = Path(__file__).resolve().parent.parent / 'src/main/resources/assets/projection_network/textures'
SIZE = 16
METAL = '#52616b'
EDGE = '#819098'
DARK = '#263139'
OUTPUT = '#e98a38'
HIGHLIGHT = '#ffcb79'
CYAN = '#22bbce'


def save(image, path):
    target = ROOT / path
    target.parent.mkdir(parents=True, exist_ok=True)
    image.save(target)


def item(name, pixels, palette):
    rows = pixels.strip().splitlines()
    assert len(rows) == SIZE and all(len(row) == SIZE for row in rows), name
    image = Image.new('RGBA', (SIZE, SIZE))
    for y, row in enumerate(rows):
        for x, char in enumerate(row):
            if char != '.':
                image.putpixel((x, y), (*bytes.fromhex(palette[char]), 255))
    save(image, 'item/' + name + '.png')


# One common steel shell keeps the three machines recognizable from their sides.
def shell():
    image = Image.new('RGB', (SIZE, SIZE), DARK)
    pen = ImageDraw.Draw(image)
    pen.rectangle((1, 1, 14, 14), fill=METAL)
    pen.line((1, 14, 1, 1, 14, 1), fill='#73818a')
    pen.line((2, 14, 14, 14, 14, 2), fill='#3c4852')
    for x, y in [(2, 2), (13, 2), (2, 13), (13, 13)]:
        pen.point((x, y), fill=EDGE)
    return image


for name, color, light in [('absorber', CYAN, '#94e4e4'), ('exporter', OUTPUT, HIGHLIGHT)]:
    for face in ['front', 'side', 'top']:
        image = shell()
        pen = ImageDraw.Draw(image)
        if face == 'front':
            pen.rectangle((3, 3, 12, 12), fill=DARK, outline='#35444e')
            pen.rectangle((4, 4, 11, 11), outline=color)
            if name == 'absorber':
                for y in [6, 8, 10]:
                    pen.line((6, y, 9, y), fill='#4b8190')
                pen.polygon([(2, 6), (4, 8), (2, 9)], fill=light)
                pen.polygon([(13, 6), (11, 8), (13, 9)], fill=light)
            else:
                pen.polygon([(5, 7), (8, 7), (8, 5), (11, 8), (8, 10), (8, 8), (5, 8)], fill=light)
            pen.line((5, 13, 10, 13), fill=color)
        elif face == 'side':
            for y in [5, 8, 11]:
                pen.line((4, y, 11, y), fill=DARK)
                pen.line((4, y + 1, 11, y + 1), fill='#697780')
            pen.line((2, 5, 2, 10, 4, 12), fill=color)
            pen.point((12, 4), fill=light)
        else:
            pen.polygon([(5, 3), (10, 3), (12, 5), (12, 10), (10, 12), (5, 12), (3, 10), (3, 5)],
                        fill=DARK, outline=EDGE)
            pen.rectangle((5, 5, 10, 10), outline=color)
            pen.line((7, 7, 8, 7, 8, 8), fill=light)
        save(image, 'block/' + name + '_' + face + '.png')

# Blank glass and an unmarked metal lid; the live readout is in the monitor UI.
image = shell()
pen = ImageDraw.Draw(image)
pen.rectangle((1, 2, 14, 13), fill='#8a9699')
pen.rectangle((2, 3, 13, 12), fill='#18232a')
pen.rectangle((3, 4, 12, 11), fill='#263941')
pen.rectangle((3, 4, 12, 5), fill='#2e4149')
pen.line((3, 4, 10, 4), fill='#3c5057')
save(image, 'block/flow_monitor_front.png')
save(shell(), 'block/flow_monitor_top.png')

# Same pixel footprint, pose, and eye positions as the vanilla totem.
item('network_totem', """
................
.....BBBBBB.....
....BGGGGGGB....
....AGIIHHGA....
....AFFHGFFA....
....AIeFFIeA....
....AecIHecA....
....ADFHGFDA....
.BBBBADGGDABBBB.
.BGFAGFttFDADFA.
..AABHtsutFBAA..
....BGFttFDA....
....ABBBBBBA....
.....AFDDDA.....
.....AFDDFA.....
......AAAA......
""", {
    'A': '29363f', 'B': '414e57', 'D': '63717a', 'F': '89959b',
    'G': 'a6afb1', 'H': 'bbc2c2', 'I': 'dae0dc',
    'c': 'e37726', 'e': 'ffb34f', 't': '188eaa', 's': '94f3ef', 'u': '22bbce',
})

# Eye-of-ender sized orb; a cool metal rim surrounds a luminous cyan iris.
item('network_core', """
................
................
.......DCC......
.....DDEEECC....
....DEGGGGGDC...
...CEGLKIHGGDC..
...CGLKJCFHGGB..
..CDGKJCACFHGDB.
..CDHHICACFHGDB.
..CDGHFCACIHHDB.
...CEGHICJHEGB..
...CDEGHFHEHDB..
....BDEEEEGDB...
.....BBDDDBB....
.......BBB......
................
""", {
    'A': '103646', 'B': '253039', 'C': '384b56', 'D': '61737e', 'E': '8a999f',
    'F': '15869d', 'G': '158197', 'H': '22bbce', 'I': '36c8d1', 'J': '73dedd',
    'K': '94f3ef', 'L': 'defaf2',
})

# Keep the tilted case, three fletchings, angled strap, and exporter-orange binding.
item('network_quiver', """
.........w......
.........fW.....
......wf.s..w...
......fw.s.fW...
......s..s.fs...
.....OO..s.s....
....dhoOOd.s....
....dbbhoOOod...
...dmbbbbhOod...
...dmbbBOobd....
...dmBohbbd.....
..dBoohmbbd.....
..dobmmmbd......
..ddoobbbd......
....dboOd.......
.....ddd........
""", {
    'd': '2e302f', 'b': '4b5153', 'm': '667071', 'h': '794b31', 'B': '99613e',
    'o': 'ba743f', 'O': 'ee9b48', 's': '9f794e',
    'w': 'c5bda5', 'W': '827d70', 'f': 'ece6d4',
})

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
