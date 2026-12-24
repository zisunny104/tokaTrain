"""Writes the resource pack of the car (assets/resource_pack): model, texture and client entity. Run from anywhere.

Units are 1/16 block. x is across (the car is 48 wide), y is up from the floor one walks on, z is along the car
(a body of 176 and a connection of 16 at each end). The front is toward -z and the right toward -x, as in every Bedrock
model. One geometry for each state of the doors, and one for the doors shutting the gangway at the two ends of a set.
With "--preview file.png" a rough picture is drawn as well.
"""
import json
import math
import sys
from pathlib import Path

from PIL import Image, ImageDraw

PACK = Path(__file__).resolve().parent.parent / 'src/main/resources/assets/resource_pack'
VERSION = [0, 23, 0]

COLOURS = {
    'body': (214, 218, 222), 'stripe': (36, 84, 160), 'roof': (66, 70, 78), 'door': (224, 122, 40),
    'floor': (104, 108, 114), 'seat': (44, 104, 170), 'bellows': (32, 32, 36), 'frame': (52, 55, 62),
    'wheel': (24, 24, 26), 'pole': (236, 190, 40), 'light': (255, 248, 214), 'inside': (232, 228, 216),
    'tail': (232, 36, 36), 'signal': (255, 150, 20), 'unlit': (92, 70, 48), 'glass': (22, 30, 40),
}
# These shine in the dark: the material takes a low alpha as light of its own.
GLOWING = {'light', 'tail', 'signal'}
# How solid the dark window panes are; they are a bone of their own, drawn with a material that blends.
GLASS_ALPHA = 120
NAMES = list(COLOURS)

cubes = []
# cubes turned about x, by their place in the list: pivot and degrees
tilts = {}


def box(colour, x0, x1, y0, y1, z0, z1):
    cubes.append((colour, (x0, y0, z0), (x1 - x0, y1 - y0, z1 - z0)))


def both(colour, x0, x1, y0, y1, z0, z1):
    """The same piece on the right and on the left."""
    box(colour, x0, x1, y0, y1, z0, z1)
    box(colour, -x1, -x0, y0, y1, z0, z1)


def wall(z0, z1, windows, bench=True):
    """A stretch of side wall between doors: panel, stripe, windows between pillars, top."""
    both('body', 22, 24, 0, 10, z0, z1)
    both('stripe', 22, 24, 10, 14, z0, z1)
    both('body', 22, 24, 14, 18, z0, z1)
    both('body', 22, 24, 33, 40, z0, z1)
    pane = (z1 - z0 - 3 * (windows + 1)) / windows
    for i in range(windows + 1):
        start = z0 + i * (pane + 3)
        both('body', 22, 24, 18, 33, start, start + 3)
        if i < windows:
            both('glass', 22.7, 23.3, 18, 33, start + 3, start + 3 + pane)
    if not bench:
        return
    # bench along the wall, with its back, and a pole at either end
    both('seat', 13, 22, 5, 8, z0 + 2, z1 - 2)
    both('seat', 20, 22, 8, 17, z0 + 2, z1 - 2)
    both('frame', 18, 22, 0, 5, z0 + 2, z0 + 4)
    both('frame', 18, 22, 0, 5, z1 - 4, z1 - 2)
    both('pole', 12, 13, 0, 40, z0 + 1, z0 + 2)
    both('pole', 12, 13, 0, 40, z1 - 2, z1 - 1)


def doors(z0, open_right, open_left):
    """
    A doorway of two blocks with two leaves, flush with the wall when shut. Open ones have come out and slid along the
    outside of the wall, so they cut through neither the wall nor what stands inside.
    """
    both('body', 22, 24, 36, 40, z0, z0 + 32)
    for sign, is_open in ((-1, open_right), (1, open_left)):
        x0, x1 = sorted((sign * 24.3, sign * 25.5)) if is_open else sorted((sign * 22, sign * 23))
        for leaf, away in ((z0, -16), (z0 + 16, 16)):
            # shut leaves leave a thin gap between them for the rubber strip
            near, far = leaf, leaf + 16
            if is_open:
                near, far = near + away, far + away
            elif away < 0:
                far -= 0.5
            else:
                near += 0.5
            box('door', x0, x1, 0, 15, near, far)
            box('door', x0, x1, 31, 36, near, far)
            box('door', x0, x1, 15, 31, near, near + 4)
            box('door', x0, x1, 15, 31, far - 4, far)
            box('glass', (x0 + x1) / 2 - 0.2, (x0 + x1) / 2 + 0.2, 15, 31, near + 4, far - 4)
        if not is_open:
            box('frame', x0, x1, 0, 36, z0 + 15.5, z0 + 16.5)


def cab():
    """
    The front of the head car: a chair on each side facing forward, behind the windows of the end wall, and a low desk
    before the left one, the driver's.
    """
    for sign in (-1, 1):
        def side(colour, x0, x1, y0, y1, z0, z1):
            box(colour, *sorted((sign * x0, sign * x1)), y0, y1, z0, z1)
        side('frame', 14, 18, 0, 5, -66, -62)
        side('seat', 11, 21, 5, 8, -70, -59)
        side('seat', 11, 21, 8, 21, -61, -58)
    # a glazed partition before the first doors, with the way through in the middle
    for sign in (-1, 1):
        def panel(colour, x0, x1, y0, y1, z0=-58, z1=-56):
            box(colour, *sorted((sign * x0, sign * x1)), y0, y1, z0, z1)
        panel('body', 9, 22, 0, 14)
        panel('frame', 8, 9, 0, 33)
        panel('body', 21, 22, 14, 33)
        panel('glass', 9, 21, 14, 33, -57.3, -56.7)
        panel('body', 8, 22, 33, 40)
    box('body', -8, 8, 33, 40, -58, -56)
    # the left of a model looking toward -z is +x
    box('frame', 10, 22, 0, 13, -88, -82)
    box('roof', 9, 22, 13, 15, -88, -79)
    box('signal', 12, 14, 15, 15.6, -84, -82)
    box('tail', 16, 18, 15, 15.6, -84, -82)
    box('light', 19, 21, 15, 15.6, -84, -82)


def car(open_right=False, open_left=False, head=False, twin=False):
    cubes.clear()
    box('floor', -24, 24, -4, 0, -88, 88)
    box('frame', -21, 21, -9, -4, -94, 94)
    for centre in (-64, 64):
        box('frame', -17, 17, -13, -9, centre - 16, centre + 16)
        for axle in (centre - 9, centre + 9):
            both('wheel', 14, 17, -16, -8, axle - 4, axle + 4)
    wall(-88, -56, 2, bench=not head)
    if head:
        cab()
    if twin:
        # a car on its own drives from either end: the same desk, turned about
        start = len(cubes)
        cab()
        for i in range(start, len(cubes)):
            colour, (x, y, z), (width, height, depth) = cubes[i]
            cubes[i] = (colour, (-x - width, y, -z - depth), (width, height, depth))
    wall(-24, 24, 3)
    wall(56, 88, 2, bench=not twin)
    doors(-56, open_right, open_left)
    doors(24, open_right, open_left)
    box('roof', -24, 24, 40, 44, -96, 96)
    box('roof', -20, 20, 44, 47, -94, 94)
    box('roof', -13, 13, 47, 49, -64, 64)
    both('light', 9, 12, 39, 40, -86, 86)
    # an air conditioner toward each end of the roof, with its grilles on top
    for z0 in (-46, 14):
        box('body', -15, 15, 49, 53, z0, z0 + 32)
        for grille in (z0 + 4, z0 + 18):
            box('frame', -11, 11, 53, 53.6, grille, grille + 10)
    for end in (-1, 1):
        # the shell goes half a block past the saloon, leaving a small landing before the gangway
        near, far = sorted((end * 88, end * 96))
        box('floor', -24, 24, -4, 0, near, far)
        both('body', 22, 24, 0, 10, near, far)
        both('stripe', 22, 24, 10, 14, near, far)
        both('body', 22, 24, 14, 40, near, far)
        # the end wall of the car, thick, with a window on each side of the way through
        near, far = sorted((end * 91, end * 96))
        both('body', 8, 22, 0, 10, near, far)
        both('stripe', 8, 22.1, 10, 14, *sorted((end * 91, end * 96)))
        both('body', 8, 22, 14, 18, near, far)
        both('body', 8, 11, 18, 33, near, far)
        both('body', 19, 22, 18, 33, near, far)
        both('body', 8, 22, 33, 40, near, far)
        both('glass', 11, 19, 18, 33, *sorted((end * 93.2, end * 93.8)))
        box('body', -8, 8, 33, 40, near, far)
        # only half a block of gangway shows, in the middle, meeting the next car's
        near, far = sorted((end * 96, end * 104))
        box('floor', -9, 9, -4, 0, near, far)
        # the floor between cars gives: folds of rubber, with a steel tread plate lying over the middle
        for i in range(8):
            box('bellows' if i % 2 == 0 else 'frame', -9, 9, 0, 0.3, *sorted((end * (96 + i), end * (97 + i))))
        box('floor', -7, 7, 0.3, 0.7, *sorted((end * 93, end * 99)))
        both('pole', 6, 7, 0.7, 0.9, *sorted((end * 93, end * 99)))
        near, far = sorted((end * 96, end * 102))
        both('bellows', 9, 11, -4, 33, near, far)
        box('bellows', -11, 11, 33, 35, near, far)
        near, far = sorted((end * 102, end * 104))
        both('frame', 9, 13, -4, 36, near, far)
        box('frame', -9, 9, 33, 36, near, far)
    indicators(open_right, open_left)


def joint():
    """
    The folds over the place two cars meet, a block long and a sixteenth inside the folds of the cars, so that it only
    shows where a bend or a slope pulls those apart.
    """
    cubes.clear()
    box('floor', -8, 8, -3.5, -0.5, -8, 8)
    both('bellows', 9.2, 10.8, -3.5, 32.8, -8, 8)
    box('bellows', -10.8, 10.8, 33.2, 34.8, -8, 8)


def arm(x0, x1, y0, z0, y1, z1, thick=1.6):
    """A straight bar from one height and place along the car to another, turned about its middle."""
    y, z, length = (y0 + y1) / 2, (z0 + z1) / 2, math.hypot(y1 - y0, z1 - z0)
    # a positive turn about x lifts the +z end
    angle = math.degrees(math.atan2(y1 - y0, z1 - z0))
    angle = angle - 180 if angle > 90 else angle + 180 if angle < -90 else angle
    box('wheel', x0, x1, y - thick / 2, y + thick / 2, z - length / 2, z + length / 2)
    tilts[len(cubes) - 1] = ((0, y, z), round(angle, 3))


def pantograph():
    """A single folded-diamond current collector near one end of the roof: two straight arms on each side."""
    cubes.clear()
    middle = 66
    box('frame', -10, 10, 49, 51, middle - 12, middle + 12)
    both('inside', 7, 9, 51, 53, middle - 9, middle - 6)
    both('inside', 7, 9, 51, 53, middle + 6, middle + 9)
    box('frame', -9, 9, 53, 54, middle - 10, middle + 10)
    # the strips reach 64, the foot of the iron bars that are the wire, five blocks above the rail
    foot, knee, head = (54.5, middle - 6), (58.5, middle + 10), (62.5, middle - 6)
    for sign in (-1, 1):
        x0, x1 = sorted((sign * 4, sign * 5.6))
        arm(x0, x1, *foot, *knee)
        arm(x0, x1, *knee, *head)
    # the joints
    for y, z in (foot, knee, head):
        box('wheel', -6, 6, y - 1, y + 1, z - 1, z + 1)
    # the head: two contact strips along the width, joined at their ends
    box('wheel', -14, 14, 62.5, 64, middle - 9, middle - 7)
    box('wheel', -14, 14, 62.5, 64, middle - 5, middle - 3)
    both('wheel', 14, 16, 61, 64, middle - 9, middle - 3)
    box('wheel', -1, 1, 61.5, 62.5, middle - 9, middle - 3)


def indicators(open_right, open_left):
    """A small lamp over each doorway, lit while its doors are open."""
    for sign, lit in ((-1, open_right), (1, open_left)):
        for z0 in (-56, 24):
            x0, x1 = sorted((sign * 24, sign * 24.4))
            box('signal' if lit else 'unlit', x0, x1, 36.5, 39, z0 + 13, z0 + 19)


def cover(lamp='light', shut=True):
    """
    The door in the gangway at an outer end of the set, drawn for the front. The lamps beside it stay when it is open,
    the leaf then standing aside against the end wall.
    """
    cubes.clear()
    if shut:
        box('inside', -9, 9, 0, 18, -102, -100.5)
        box('inside', -9, 9, 30, 33, -102, -100.5)
        both('inside', 6, 9, 18, 30, -102, -100.5)
        box('glass', -6, 6, 18, 30, -101.5, -101)
    else:
        box('inside', 9, 10.5, 0, 33, -106, -104)
    # lamps on the end wall: white at the front of the set, red at its back
    for y0, y1 in ((3, 8), (34.5, 38)):
        # a rim standing proud of the end wall, the lamp lying deep inside it
        both('frame', 12.5, 20.5, y1, y1 + 1.5, -98, -96)
        both('frame', 12.5, 20.5, y0 - 1.5, y0, -98, -96)
        both('frame', 12.5, 14, y0, y1, -98, -96)
        both('frame', 19, 20.5, y0, y1, -98, -96)
        both(lamp, 14, 19, y0, y1, -96.4, -96)


GEOMETRIES = {'closed': lambda: car(), 'left': lambda: car(open_left=True), 'right': lambda: car(open_right=True),
              'both': lambda: car(True, True), 'cover': cover,
              'tail': lambda: cover('tail'),
              'head': lambda: car(head=True), 'head_left': lambda: car(open_left=True, head=True),
              'head_right': lambda: car(open_right=True, head=True), 'head_both': lambda: car(True, True, head=True),
              'pantograph': pantograph, 'cover_open': lambda: cover(shut=False),
              'tail_open': lambda: cover('tail', shut=False), 'joint': joint}


TWINS = {'twin': lambda: car(head=True, twin=True), 'twin_left': lambda: car(open_left=True, head=True, twin=True),
         'twin_right': lambda: car(open_right=True, head=True, twin=True),
         'twin_both': lambda: car(True, True, head=True, twin=True)}


def long_body(build):
    """Add one block each side of the centre. Keep doors, bogies and end walls aligned."""
    def generate():
        build()
        for i, (colour, (x, y, z), (width, height, depth)) in enumerate(cubes):
            end = z + depth
            if z < 0 < end:
                z -= 16
                depth += 32
            else:
                z += 16 if z >= 0 else -16
            cubes[i] = (colour, (x, y, z), (width, height, depth))
    return generate


for key, build in list(GEOMETRIES.items()):
    GEOMETRIES['long_' + key] = build if key in ('joint', 'pantograph') else long_body(build)
# After the others, so that no earlier shape changes its number: 28 to 31, and 32 to 35 for the long car.
GEOMETRIES.update(TWINS)
for key, build in TWINS.items():
    GEOMETRIES['long_' + key] = long_body(build)


def uv(colour):
    i = NAMES.index(colour)
    return [i % 4 * 16 + 4, i // 4 * 16 + 4]


def write(path, data):
    target = PACK / path
    target.parent.mkdir(parents=True, exist_ok=True)
    target.write_text(json.dumps(data, separators=(',', ':')) + '\n', encoding='utf-8')


def pack():
    write('manifest.json', {'format_version': 2, 'header': {
        'name': 'tokaTrain', 'description': 'tokaTrain 車廂', 'uuid': '6f1d1a52-9a43-4f4e-9d0b-3c8a2b7e5c10',
        'version': VERSION, 'min_engine_version': [1, 20, 0]}, 'modules': [
        {'type': 'resources', 'uuid': 'b4c3a7d9-1e25-4a8f-8b66-0f5d9c2e7a41', 'version': VERSION}]})
    # what the client says to somebody sitting, in place of the bare key
    languages = {'en_US': ('Sneak to get up', 'Train car'), 'zh_TW': ('潛行起身', '車廂'), 'zh_CN': ('潜行起身', '车厢')}
    write('texts/languages.json', list(languages))
    for code, (leave, name) in languages.items():
        (PACK / f'texts/{code}.lang').write_text(f'action.hint.exit.toka:car={leave}\nentity.toka:car.name={name}\n', encoding='utf-8')
    write('entity/toka_car.entity.json', {'format_version': '1.10.0', 'minecraft:client_entity': {'description': {
        'identifier': 'toka:car', 'materials': {'default': 'entity_emissive_alpha', 'glass': 'entity_alphablend'},
        'textures': {'default': 'textures/entity/toka_car'},
        'geometry': {name: 'geometry.toka_car_' + name for name in GEOMETRIES},
        'render_controllers': ['controller.render.toka_car'],
        'animations': {'tip': 'animation.toka_car.tip'}, 'scripts': {'animate': ['tip']}}}})
    # the car tips with the slope: the server sends 90 plus the degrees as the mark variant
    turn = {'rotation': ['query.mark_variant > 0 ? query.mark_variant - 90 : 0', 0, 0]}
    write('animations/toka_car.animation.json', {'format_version': '1.8.0', 'animations': {
        'animation.toka_car.tip': {'loop': True, 'bones': {'car': turn, 'glass': turn}}}})
    write('render_controllers/toka_car.render_controllers.json', {'format_version': '1.8.0', 'render_controllers': {
        'controller.render.toka_car': {
            'arrays': {'geometries': {'Array.shape': ['Geometry.' + name for name in GEOMETRIES]}},
            'geometry': 'Array.shape[query.variant]', 'materials': [{'*': 'Material.default'}, {'glass': 'Material.glass'}],
            'textures': ['Texture.default']}}})
    faces = ('north', 'south', 'east', 'west', 'up', 'down')
    shapes = []
    for name, build in GEOMETRIES.items():
        tilts.clear()
        build()
        shapes.append({'description': {'identifier': 'geometry.toka_car_' + name, 'texture_width': 64, 'texture_height': 64,
                                       'visible_bounds_width': 18 if name.startswith('long_') else 16, 'visible_bounds_height': 6,
                                       'visible_bounds_offset': [0, 1, 0]},
                       'bones': [{'name': bone, 'pivot': [0, 0, 0], 'cubes': [
                           {**({'pivot': list(tilts[i][0]), 'rotation': [tilts[i][1], 0, 0]} if i in tilts else {}),
                            'origin': list(origin), 'size': list(size),
                            'uv': {f: {'uv': uv(c), 'uv_size': [8, 8]} for f in faces}}
                           for i, (c, origin, size) in enumerate(cubes) if (c == 'glass') == (bone == 'glass')]}
                           for bone in ('car', 'glass')]})
    write('models/entity/toka_car.geo.json', {'format_version': '1.12.0', 'minecraft:geometry': shapes})
    if '--geometry-only' in sys.argv:
        return
    texture = Image.new('RGBA', (64, 64), (0, 0, 0, 0))
    draw = ImageDraw.Draw(texture)
    for i, name in enumerate(NAMES):
        x, y = i % 4 * 16, i // 4 * 16
        draw.rectangle([x, y, x + 15, y + 15], fill=COLOURS[name] + (10 if name in GLOWING else GLASS_ALPHA if name == 'glass' else 255,))
    (PACK / 'textures/entity').mkdir(parents=True, exist_ok=True)
    texture.save(PACK / 'textures/entity/toka_car.png')


def preview(path):
    """Isometric picture from above the right side, roof left off on the second view to show the inside."""
    def project(x, y, z, top):
        return 500 + (z * 3.4 - x * 2.2), top + (z * 1.1 + x * 1.7) - y * 3.0

    image = Image.new('RGB', (1100, 1250), (150, 190, 225))
    draw = ImageDraw.Draw(image)
    for top, roof in ((330, True), (860, False)):
        parts = [c for c in cubes if roof or (c[0] != 'roof' and c[1][1] < 36 and not (c[1][0] > 21 and c[0] != 'seat'))]
        faces = []
        for colour, (x, y, z), (w, h, d) in parts:
            step = 8.0
            n = max(1, int(d // step))
            for i in range(n):
                a, b = z + d * i / n, z + d * (i + 1) / n
                faces.append((colour, 1.0, [(x, y + h, a), (x + w, y + h, a), (x + w, y + h, b), (x, y + h, b)]))
                faces.append((colour, 0.8, [(x + w, y, a), (x + w, y + h, a), (x + w, y + h, b), (x + w, y, b)]))
            faces.append((colour, 0.62, [(x, y, z + d), (x + w, y, z + d), (x + w, y + h, z + d), (x, y + h, z + d)]))
        # farther first: the viewer is toward +x, +y and +z
        faces.sort(key=lambda f: sum(p[0] * 0.55 + p[1] * 0.65 + p[2] * 0.25 for p in f[2]) / 4)
        for colour, shade, points in faces:
            draw.polygon([project(*p, top) for p in points], fill=tuple(int(v * shade) for v in COLOURS[colour]))
    image.save(path)


if __name__ == '__main__':
    pack()
    if '--preview' in sys.argv:
        # one car with the left doors open and the cover on its front
        car(open_left=True)
        whole = list(cubes)
        cover()
        cubes.extend(whole)
        preview(sys.argv[sys.argv.index('--preview') + 1])
    print(len(GEOMETRIES), 'geometries')
