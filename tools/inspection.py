"""Build the standalone tamping machine with the shared Bedrock exporter."""
import json
from pathlib import Path
from zipfile import ZipFile, ZipInfo, ZIP_DEFLATED
import car_model as m

root = Path(__file__).resolve().parents[1]
out = root / 'output'
out.mkdir(exist_ok=True)
folder = root / 'packs/inspection'
m.PACK = folder / 'resource_pack'
m.VERSION = [1, 0, 0]
m.COLOURS.update(body=(255,194,20), stripe=(29,35,42), door=(244,156,12),
                 roof=(57,63,69), seat=(52,70,78), frame=(40,44,47),
                 signal=(255,103,0), inside=(255,198,24), glass=(39,78,94))
box, both = m.box, m.both

def inspection(open_right=False, open_left=False):
    m.cubes.clear()
    box('frame',-10,10,-6,0,-98,98)
    box('floor',-23,23,-2,0,-96,96)
    both('body',18,23,-6,-2,-96,96)
    for end in (-1,1):
        def part(c,x,X,y,Y,z,Z):
            both(c,x,X,y,Y,*sorted((end*z,end*Z)))
        def span(c,w,y,Y,z,Z):
            box(c,-w,w,y,Y,*sorted((end*z,end*Z)))
        span('frame',19,-11,-6,47,83)
        for z in (53,75):
            part('wheel',13,17,-16,-7,z-5,z+5)
            part('floor',17,20,-13,-8,z-3,z+3)
        span('bellows',23,-6,3,91,97)
        span('frame',5,-6,-1,97,104)
        part('signal',16,21,0,2,97,98)
        # High driving cab and shorter rear service cab.
        h = 46 if end == 1 else 39
        start = 56 if end == 1 else 66
        part('body',19,22,0,10,start,93)
        part('body',9,19,0,10,88,93)
        part('frame',19,21,10,13,start,92)
        part('glass',19,20,13,h-5,start+1,91)
        part('glass',9,19,10,h-5,90,91)
        part('frame',9,17,0,13,79,85)
        part('light',11,15,13,14,80,83)
        for z in (start, start+12,89):
            part('body',19,22,10,h-3,z,z+3)
        part('frame',8,9,13,h-4,91,92)
        span('body',22,h-5,h-1,start,92)
        span('roof',23,h-1,h+2,start-2,95)
        span('light',7,h-4,h-2,92,93)
        span('frame',9,h+2,h+4,73,81)
        span('signal',3,h+4,h+8,74,80)
        # Sliding safety gates at both access platforms.
        for side,opened in ((1,open_right),(-1,open_left)):
            x,X = sorted((22.2*side,23.2*side))
            z = 57 if opened else 24
            for y in (2,10,18):
                box('pole',x,X,y,y+2,*sorted((end*z,end*(z+32))))
            for dz in (0,30):
                box('pole',x,X,0,19,*sorted((end*(z+dz),end*(z+dz+2))))
        part('seat',12,21,5,9,10,22)
        part('frame',14,19,0,5,12,20)
        part('seat',20,22,9,18,10,22)
        part('body',16,21,0,36,21,24)
        part('body',16,21,0,36,54,57)
        part('body',16,21,32,37,0,66)
        part('frame',12,16,37,39,0,67)
    # Offset power unit, radiator shutters and exhaust.
    box('body',-15,15,36,44,-65,-12)
    both('frame',15,16,38,43,-61,-21)
    for z in range(-60,-21,4):
        both('floor',16,17,38,43,z,z+1)
    box('roof',-13,13,44,46,-59,-32)
    box('frame',-12,-8,44,53,-23,-19)
    box('bellows',-13,-7,53,55,-24,-18)
    # Split tamping heads and exposed piston rods.
    both('frame',14,23,23,32,-10,10)
    for z in (-6,6):
        both('door',17,23,9,27,z-3,z+3)
        both('inside',18,22,1,9,z-2,z+2)
        both('frame',17,23,-9,1,z-4,z+4)
        for dz in (-3,2):
            both('wheel',18,21,-15,-9,z+dz,z+dz+2)
        both('bellows',21,23,27,40,z-1,z+1)
    both('bellows',21,23,39,41,-7,7)
    for z in (32,44):
        both('door',12,18,-12,-6,z-4,z+4)
        both('frame',18,20,-14,-9,z-3,z+3)

def end_lights(lamp):
    m.cubes.clear()
    both('frame',11,21,3,9,-94,-93)
    both(lamp,13,19,4,8,-95,-94)

for k in ('cover','cover_open','tail','tail_open'):
    m.GEOMETRIES[k] = lambda key=k: end_lights('tail' if key.startswith('tail') else 'light')

for key in ['closed','left','right','both','head','head_left','head_right','head_both']:
    def build(k=key):
        inspection(k.endswith(('right','both')), k.endswith(('left','both')))
    m.GEOMETRIES[key] = build
    m.GEOMETRIES['long_'+key] = m.long_body(build)
m.pack()
for file in sorted(m.PACK.rglob('*')):
    if not file.is_file():
        continue
    if file.suffix in ('.json','.lang'):
        text = file.read_text(encoding='utf8').replace('toka_car','toka_inspection').replace('toka:car','toka:inspection')
        if file.name == 'manifest.json':
            data = json.loads(text)
            data['header'].update(name='tokaTrain Inspection',description='Inspection car',uuid='88b6ae23-a6dc-42ea-b468-d51300d93057')
            data['modules'][0]['uuid']='d01d6a41-0880-4d2b-937d-f73a0ac5ba9a'
            text = json.dumps(data,indent=1)
        file.write_text(text,encoding='utf8')
    if 'toka_car' in file.name:
        file.replace(file.with_name(file.name.replace('toka_car','toka_inspection')))
with ZipFile(out/'inspection.zip','w',ZIP_DEFLATED) as archive:
    for file in sorted(folder.rglob('*')):
        if file.is_file():
            archive.writestr(ZipInfo(file.relative_to(folder.parent).as_posix()), file.read_bytes(), ZIP_DEFLATED)
inspection()
whole = list(m.cubes)
end_lights('light')
whole.extend((c,(x,y,-z-d),(w,h,d)) for c,(x,y,z),(w,h,d) in m.cubes)
end_lights('tail')
m.cubes.extend(whole)
m.preview(out/'inspection.png')

bundle = root / 'src/main/resources/bundled/inspection.zip'
bundle.parent.mkdir(exist_ok=True)
bundle.write_bytes((out/'inspection.zip').read_bytes())
