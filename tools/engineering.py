"""Build both train ZIPs from the preview geometry. Python, Pillow, NumPy."""
import json, uuid, io
from zipfile import ZipFile, ZipInfo, ZIP_DEFLATED
from PIL import Image
import stock_preview as m

# device, how far out from the middle, foot of the panel and place along the car; by kind of car (maintenance last)
CONTROLS={False:(('sensor',22.4,-6,0),('bow',14,44,21)),True:(('lift',22,3,0),('boom',22,3,72))}

def subtract(cube,hole):
    """Split one (lo,hi,uv) cube into the parts outside the hole (lo,hi)."""
    lo,hi,uv=list(cube[0]),list(cube[1]),cube[2]
    if any(hi[i]<=hole[0][i] or lo[i]>=hole[1][i] for i in range(3)):
        return [cube]
    parts=[]
    for i in range(3):
        if lo[i]<hole[0][i]:
            parts.append((lo[:],hi[:i]+[hole[0][i]]+hi[i+1:],uv))
            lo[i]=hole[0][i]
        if hi[i]>hole[1][i]:
            parts.append((lo[:i]+[hole[1][i]]+lo[i+1:],hi[:],uv))
            hi[i]=hole[1][i]
    return parts

def pane(lo,hi,uv):
    """The opening behind a window pane, or None for other glass-coloured parts."""
    size=[hi[i]-lo[i] for i in range(3)]
    for axis,other,inner in ((0,2,19),(2,0,81)):
        if size[axis]<=1.5 and size[other]>4 and size[1]>2:
            a,b=list(lo),list(hi)
            if lo[axis]>0:
                a[axis]=min(inner,lo[axis])
            else:
                b[axis]=max(-inner,hi[axis])
            if a[axis]<b[axis]:
                return a,b

def clean(groups):
    """Open the walls behind windows, then let later cubes replace earlier ones
    so that no two faces of a bone share a plane."""
    holes=[h for h in (pane(*c) for c in groups.get('glass',[])) if h]
    for name,cubes in groups.items():
        done=[]
        for cube in cubes:
            done=[part for old in done for part in subtract(old,cube[:2])]+[cube]
        if name!='glass':
            for hole in holes:
                done=[part for old in done for part in subtract(old,hole)]
        groups[name]=done

def export(id, name, mt):
    def uid(s):
        return str(uuid.uuid5(uuid.NAMESPACE_URL,'tokaTrain/'+id+'/'+s))
    data = {}
    def write(path,obj):
        data['resource_pack/'+path]=json.dumps(obj,separators=(',',':')).encode()
    menu='lift, boom' if mt else 'sensor, bow'
    slots=('lift','boom') if mt else ('left','right')
    data['train.yml']=f"""id: {id}
uuid: {uid('model')}
version: 1.0.3
{'double-cab: false' if mt else 'double-cab: true'}
format: 1
name: {name}
body: {'standard' if mt else 'service'}
entity: toka:{id}
max-speed: 80
max-cars: 2
acceleration: 1.6
braking: 1.6
pantograph: false
controls:
  doors: {str(not mt).lower()}
  slot-5: {slots[0]}
  slot-6: {slots[1]}
  menu: [{menu}, lights, beacon]
""".encode()
    data['seats.yml']=b'rows: [5, 7]\n'
    data['doors.yml']=b'{}\n'
    write('manifest.json',dict(format_version=2,header=dict(name=name,description='tokaTrain',uuid=uid('pack'),version=[1,0,3],min_engine_version=[1,20,0]),modules=[dict(type='resources',uuid=uid('module'),version=[1,0,3])]))
    tex=Image.new('RGBA',(64,64))
    for i,c in enumerate(m.colors):
        x,y=i%4*16,i//4*16
        tex.paste(tuple(bytes.fromhex(c))+(10 if i in (10,11,9) else 120 if i==12 else 255,),(x,y,x+16,y+16))
    stream=io.BytesIO()
    tex.save(stream,format='PNG')
    key='toka_'+id
    data['resource_pack/textures/entity/'+key+'.png']=stream.getvalue()
    geos={}
    shapes=[]
    def bit(n,mod=2):
        return f'math.mod(math.floor(query.variant / {32*n}), {mod})'
    boom=bit(16,4)
    action={'root':{'rotation':['query.mark_variant > 0 ? query.mark_variant - 90 : 0',0,0]},
        'lamps':{'scale':bit(64)},'flash':{'scale':bit(128)+' * (math.sin(query.life_time * 720) > 0 ? 1 : 0)'}}
    if mt:
        action['lift']={'position':[0,bit(4,4)+' * 6',0]}
        action['on_lift']={'scale':bit(4,4)+' > 0'}
        action['on_boom']={'scale':boom+' > 0'}
        action['lever_lift']={'rotation':['-35 + 35 * '+bit(4,4),0,0]}
        action['lever_boom']={'rotation':['-42 + 28 * '+boom,0,0]}
        action['boom']={'rotation':[0,'('+boom+' == 2 ? -40 : ('+boom+' == 3 ? 40 : 0)) * (math.mod(query.variant, 32) >= 6 && math.mod(query.variant, 32) <= 9 ? 1 : -1)',0]}
        action['arm']={'rotation':['('+boom+' > 0 ? -45 : 0)',0,0]}
        action['jib']={'rotation':['('+boom+' > 0 ? -135 : 0)',0,0]}
        action['ext']={'scale':boom+' > 0'}
        # Turned back over, so that it hangs below the end of the unfolded arm.
        action['hook']={'rotation':[180,0,0]}
    else:
        action['sensor']={'position':[0,'-2 * '+bit(1),0]}
        action['on_sensor']={'scale':bit(1)}
        action['on_bow']={'scale':bit(2)}
        action['lever_sensor']={'rotation':['-35 + 70 * '+bit(1),0,0]}
        action['lever_bow']={'rotation':['-35 + 70 * '+bit(2),0,0]}
        action['bow']={'rotation':['-28 * '+bit(2),0,0]}
    for v in range(2 if mt else 5):
        label='g'+str(v)
        geos[label]='geometry.'+key+'_'+label
        groups={'root':[]}
        turned={}
        def cube(k,c,x,X,y,Y,z,Z):
            assert x<X and y<Y and z<Z, (k,x,X,y,Y,z,Z)
            uv=[c%4*16+4,c//4*16+4]
            groups.setdefault(k,[]).append(([x,y,z],[X,Y,Z],uv))
        if v==(1 if mt else 4):
            cube('root',7,-1,1,-4,-3,0,1)
        else:
            m.build(mt,3 if mt else v)
            for c,x,X,y,Y,z,Z in m.C:
                k='root'
                if (c,x,X,y,Y,z,Z) in m.T:
                    pivot,angle=m.T[(c,x,X,y,Y,z,Z)]
                    uv=[c%4*16+4,c//4*16+4]
                    turned.setdefault('glass' if c==12 else 'root',[]).append(dict(origin=[x,y,z],size=[round(X-x,4),round(Y-y,4),round(Z-z,4)],pivot=list(pivot),rotation=[angle,0,0],uv={f:dict(uv=uv,uv_size=[8,8]) for f in ('north','south','east','west','up','down')}))
                    continue
                if mt:
                    # Hollow cabin around aisle and driver's chair.
                    if z==-92 and y==0:
                        cube('root',8,-21,21,0,13,-92,-88)
                        for side in (-21,19):cube('root',8,side,side+2,0,13,-88,-56)
                        continue
                    if z in (-92,-91) and y in (13,16):
                        cube('root',c,-21,21,y,Y,z,z+1)
                        for side in (-21,20):cube('root',c,side,side+1,y,Y,z+1,-56)
                        continue
                    if 22.29<=abs(x)<=23 and Y<=21:continue
                    k=m.B.get((c,x,X,y,Y,z,Z),k)
                    if z>=-39 and Z<=39 and y>=32:k='lift'
                    if c==5 and y==23:
                        cube('lift',5,x,X,20,32,z,Z)
                else:
                    if c in (8,11) and y<=-9:k='sensor'
                    if c==11:c=4
                    if c==12 and y>=42:c=3
                if c==9 and y>=42:
                    cube('flash',10,x-0.1,X+0.1,y,Y+0.1,z-0.1,Z+0.1)
                    c=15
                if c==12 and k=='root':k='glass'
                cube(k,c,x,X,y,Y,z,Z)
            cube('root',3,11,20,0,7,-70,-58)
            cube('root',12,11,20,7,9,-70,-58)
            cube('root',3,11,20,9,21,-59,-57)
            cube('root',6,10,20,0,14,-86,-77)
            cube('root',11,12,18,14,15,-84,-79)
            for a in (-18,12):
                cube('lamps',11,a,a+6,10,12,-94,-93)
            if not mt:
                for x in (-5,4):cube('bow',6,x,x+1,46,47,-14,11)
                cube('bow',4,-12,12,46,48,-15,-13)
            else:
                cube('root',6,-6,6,41,42,-80,-75)
        # A desk at the other end too: the one at the head, turned about.
        if not mt and v!=4:
            for c,x,X,y,Y,z,Z in ((3,11,20,0,7,-70,-58),(12,11,20,7,9,-70,-58),(3,11,20,9,21,-59,-57),(6,10,20,0,14,-86,-77),(11,12,18,14,15,-84,-79)):
                cube('root' if c!=12 else 'glass',c,-X,-x,y,Y,-Z,-z)
            # A glazed partition between each cab and its door, with the way through in the middle.
            for e in (-1,1):
                z,Z=sorted((e*56,e*57))
                for side in (-1,1):
                    for c,x,X,y,Y in ((0,9,20,0,14),(2,8,9,0,31),(0,19,20,14,31),(12,9,19,14,31),(0,8,20,31,36)):
                        cube('root' if c!=12 else 'glass',c,*sorted((side*x,side*X)),y,Y,z,Z)
                cube('root',0,-8,8,31,36,z,Z)
        # A control stand where a click switches each device: a panel with its lamp, and a lever that leans
        # the way the device stands.
        if (v==0 if mt else v<4):
            for name,x,b,z in CONTROLS[mt]:
                for side in (-1,1):
                    def part(bone,c,x0,x1,y0,y1,z0,z1):
                        cube(bone,c,*sorted((side*x0,side*x1)),y0,y1,z0,z1)
                    part('root',6,x,x+1,b,b+7,z-7,z+7)
                    part('root',4,x+1,x+1.4,b+3.5,b+6,z+3,z+5.5)
                    part('on_'+name,10,x+1.1,x+1.6,b+3.4,b+6.1,z+2.9,z+5.6)
                    part('root',2,x+1,x+1.5,b+1,b+3,z-4,z+1)
                    part('lever_'+name,8,x+1.6,x+2.6,b+2,b+10,z-2.1,z-0.9)
                    part('lever_'+name,9,x+1.3,x+2.9,b+9.5,b+12,z-2.7,z-0.3)
        bones=[]
        clean(groups)
        for k,items in groups.items():
            items=[dict(origin=lo,size=[round(hi[i]-lo[i],4) for i in range(3)],uv={f:dict(uv=uv,uv_size=[8,8]) for f in ('north','south','east','west','up','down')}) for lo,hi,uv in items]
            bone=dict(name=k,pivot={**{'lever_'+n:[0,b+2,z-1.5] for n,x,b,z in CONTROLS[mt]},'boom':[0,18,80],'arm':[0,37,80],'jib':[0,35,43],'ext':[0,30,73],'hook':[0,30,88],'bow':[0,46,11]}.get(k,[0,0,0]),cubes=items+turned.get(k,[]))
            if k!='root':bone['parent']={'arm':'boom','jib':'arm','ext':'jib','hook':'ext'}.get(k,'root')
            bones.append(bone)
        shapes.append(dict(description=dict(identifier=geos[label],texture_width=64,texture_height=64,visible_bounds_width=18,visible_bounds_height=10,visible_bounds_offset=[0,2,0]),bones=bones))
    write('models/entity/'+key+'.geo.json',{'format_version':'1.12.0','minecraft:geometry':shapes})
    ctrl='controller.render.'+key
    anim='animation.'+key+'.controls'
    write('entity/'+key+'.entity.json',{'format_version':'1.10.0','minecraft:client_entity':dict(description=dict(identifier='toka:'+id,materials=dict(default='entity_emissive_alpha',glass='entity_alphablend'),textures=dict(default='textures/entity/'+key),geometry=geos,render_controllers=[ctrl],animations=dict(devices=anim),scripts=dict(animate=['devices'])))})
    variants=[('Geometry.g'+str((0 if mt else (i if i<4 else i-6)) if i in (0,1,2,3,6,7,8,9) else (1 if mt else 4))) for i in range(14)]
    write('render_controllers/'+key+'.json',dict(format_version='1.8.0',render_controllers={ctrl:dict(arrays={'geometries':{'Array.shape':variants}},geometry='Array.shape[math.mod(query.variant, 32)]',materials=[{'*':'Material.default'},{'glass':'Material.glass'}],textures=['Texture.default'])}))
    write('animations/'+key+'.json',dict(format_version='1.8.0',animations={anim:dict(loop=True,bones=action)}))
    m.out.mkdir(exist_ok=True)
    dest=m.out/(id+'.zip')
    with ZipFile(dest,'w') as archive:
        for n,bytes_ in sorted(data.items()):
            archive.writestr(ZipInfo(id+'/'+n),bytes_,ZIP_DEFLATED)
    folder=m.out.parent/'src/main/resources/bundled'
    folder.mkdir(exist_ok=True)
    (folder/dest.name).write_bytes(dest.read_bytes())

export('trackcheck','軌道檢測車',False)
export('catenary','電車線維修車',True)

