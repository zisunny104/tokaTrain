"""Preview-only engineering stock. Coordinates in sixteenths from walking floor."""
from pathlib import Path
import numpy as np
from PIL import Image, ImageDraw, ImageFont
import json
out=Path(__file__).resolve().parents[1]/'output'
colors='d6dade cc2042 1c1e20 3a3d40 787c7f b6b9bb 2c2e30 17181a ffc329 f08b12 fff9cf c3f4ff 566066 e84b23 2454a0 e07a28'.split()
C=[]
# Cubes turned about x (a positive turn lifts the +z end): cube -> ((0, y, z) pivot, degrees).
T={}
# Which moving part a box belongs to.
B={}
def b(c,x,X,y,Y,z,Z):
    assert X>x and Y>y and Z>z
    C.append((c,x,X,y,Y,z,Z))
def s(c,x,X,y,Y,z,Z):
    b(c,x,X,y,Y,z,Z)
    b(c,-X,-x,y,Y,z,Z)
def w(c,X,y,Y,z,Z):b(c,-X,X,y,Y,z,Z)
def build(mt,lr=0):
    C.clear()
    T.clear()
    B.clear()
    w(6,19,-6,-2,-91,91)
    w(4,22,-2,0,-92,92)
    for k in [-64,64]:
        w(7,15,-11,-6,k-15,k+15)
        for j in [k-9,k+9]:
            s(7,14,17,-16,-7,j-4,j+4)
            s(4,17,19,-13,-9,j-2,j+2)
        s(3,17,18,-11,-7,k-14,k+14)
        for j in [-3,0,3]:s(5,18,19,-11,-7,k+j-1,k+j+1)
    for e in [-1,1]:
        def r(c,x,X,y,Y,z,Z):s(c,x,X,y,Y,*sorted([e*z,e*Z]))
        def h(c,X,y,Y,z,Z):w(c,X,y,Y,*sorted([e*z,e*Z]))
        h(7,5,-7,-2,92,104)
        h(4,8,-6,-3,99,102)
        r(6,11,20,0,6,12,20)
        r(12,11,20,6,9,10,22)
        r(3,19,21,9,19,10,22)
        for side in (-1,1):
            opened=lr & (1 if side>0 else 2)
            if not mt:
                # One block wide: a single leaf that slides toward the middle.
                j=24 if opened else 40
                def panel(c,y,Y,a,d):
                    b(c,*sorted([side*22.3,side*23]),y,Y,*sorted([e*(j+a),e*(j+d)]))
                for y,Y,c in [(0,34,1),(34,36,4)]:
                    panel(c,y,Y,0,15.7)
                panel(2,16,31,3,13)
                panel(12,18,30,4,12)
                continue
            for l in [24,40]:
                j=l+((-16 if l==24 else 16) if opened else 0)
                def panel(c,y,Y,a,d):
                    b(c,*sorted([side*22.3,side*23]),y,Y,*sorted([e*(j+a),e*(j+d)]))
                for y in (1,10,20):panel(8,y,y+1.5,0,16)
                panel(6,0,21,0,1)
                panel(6,0,21,15,16)
        if not mt:
            # Stepped sloping mask, recessed windscreen, separate optical pods.
            r(0,20,22,0,36,56,83)
            r(1,22,22.2,33,36,56,83)
            r(2,22,22.1,16,32,62,81)
            r(12,22.1,22.2,17,31,64,78)
            r(0,20,22,36,39,0,84)
            h(0,22,39,41,0,76)
            h(0,22,37,39,76,83)
            h(5,18,41,42,0,74)
            h(0,21,0,12,83,92)
            h(1,21,11,15,83,93)
            h(2,20,15,19,83,93)
            # One flat raked windscreen with smooth cheeks, turned as a whole.
            def raked(c,x,X,y,Y,back,front):
                cube=(c,x,X,y,Y,*sorted([e*back,e*front]))
                b(*cube)
                T[cube]=((0,19,e*92),21.25*e)
            for side in (-1,1):
                def across(x,X):return sorted([side*x,side*X])
                raked(1,*across(18,22.15),19,38.3,83,92)
                raked(12,*across(1,17),20,37,91.4,91.8)
                raked(2,*across(17,18),19,38.3,90.8,92)
            raked(2,-1,1,19,38.3,90.8,92)
            raked(2,-17,17,19,20,90.8,92)
            raked(2,-17,17,37,38.3,90.8,92)
            h(0,19,37,38,83,85)
            r(7,9,20,4,10,92,93)
            r(10 if e<0 else 1,10,18,6,9,93,94)
            h(3,17,-7,0,84,94)
            h(7,7,-6,1,94,95)
            r(1,22,22.25,33,36,0,24)
            r(0,20,22,0,36,0,24)
            if e<0:
                r(2,22,22.2,16,30,5,19)
                r(12,22.2,22.3,17,29,6,18)
            else:
                for u in range(17,29,2):r(4,22,22.2,u,u+1,5,19)
            h(4,14,42,45,20,46)
            for j in range(23,45,3):h(3,11,45,46,j,j+1)
            # The wall beside the narrow door.
            r(0,20,22,0,36,24,40)
            r(1,22,22.25,33,36,24,40)
            # Engineering stock: warning blocks along the foot, beacons, a measuring frame underneath.
            for j in range(0,84,8):
                if not 36<=j<56:
                    r(8,22,22.4,0,4,j,j+4)
                    r(7,22,22.4,0,4,j+4,min(j+8,83))
            for x in range(-20,20,8):
                b(8,x,x+4,0,4,*sorted([e*92,e*92.4]))
                b(7,x+4,x+8,0,4,*sorted([e*92,e*92.4]))
            r(7,12,18,42,43,60,68)
            r(9,13,17,43,46,62,66)
            h(3,21,-9,-6,6,44)
            h(6,17,-12,-9,18,30)
            r(5,17,18,-10,-6,13,34)
            for j in [6,34]:
                r(8,12,21,-13,-9,j,j+9)
                r(11,14,19,-14,-13,j+2,j+7)
            for j in [27,47]:r(5,21,22,36,38,j,j+6)
        else:
            h(8,22,-4,0,0,93)
            h(6,22,-6,-4,0,93)
            r(7,10,21,-4,1,93,94)
            r(10 if e<0 else 1,12,19,-2,0,94,95)
            r(8,20,22,0,21,0,2)
            for y in (9,20):r(8,20,21,y,y+1,0,24)
            r(6,20,21,0,21,22,24)
            h(3,14,-11,-6,2,35)
            r(4,14,16,-10,-7,4,32)
            for j in range(6,31,4):r(7,16,17,-10,-7,j,j+1)
    if not mt:
        w(2,11,42,44,-10,10)
        w(5,8,44,46,-7,7)
        s(12,8,9,44,46,-5,5)
        return
    # Asymmetric tower car. Cab, lift, rear machinery and folded knuckle boom.
    w(8,21,0,13,-92,-56)
    w(6,21,13,16,-92,-56)
    w(2,21,16,35,-91,-56)
    s(12,1,19,17,34,-91.5,-91)
    for z,Z in [(-89,-74),(-72,-60)]:s(12,21,21.4,17,33,z,Z)
    w(8,22,35,39,-92,-55)
    w(6,23,39,41,-93,-54)
    s(10,10,19,36,38,-93,-92)
    s(6,11,16,41,42,-83,-77)
    s(9,12,15,42,45,-82,-78)
    for i in range(6):s(7,3+i*2,7+i*2,3+i,4+i,-92.4,-92)
    s(6,10,15,0,23,-6,6)
    s(5,11,14,23,32,-5,5)
    w(9,17,32,34,-38,38)
    w(4,19,34,35,-39,39)
    for y in [38,44]:
        s(8,18,19,y,y+1,-39,39)
        for z in [-39,38]:w(8,18,y,y+1,z,z+1)
    for z in [-39,-20,0,19,38]:s(8,18,19,35,44,z,z+1)
    w(8,20,0,15,56,89)
    s(6,20,21,4,13,61,82)
    for y in range(5,13,2):s(4,21,21.5,y,y+.6,62,81)
    w(6,17,15,18,58,90)
    # Knuckle boom: the column swings, the main arm lifts on top of it, the outer arm folds under the main one.
    def part(bone,c,X,y,Y,z,Z):
        w(c,X,y,Y,z,Z)
        B[C[-1]]=bone
    part('boom',13,8,18,39,75,86)
    part('boom',7,9,35,39,78,82)
    part('arm',13,5,34,40,42,80)
    part('arm',7,3,40,42,47,74)
    part('arm',7,6,33,37,41,45)
    part('jib',13,4,27,33,43,73)
    part('jib',5,2,33,34,50,66)
    # Only there once unfolded: the sliding end and the hook.
    part('ext',5,3,28,32,73,89)
    part('ext',7,4,27,33,87,89)
    part('hook',7,1,26,30,87.5,88.5)
    part('hook',8,3,22,26,86,90)
def render(mt):
    scale=2
    img=Image.new('RGB',(1600,850),'#eef2f4')
    draw=ImageDraw.Draw(img)
    def label(x,y,t,n,c='#182d40',font='bahnschrift.ttf'):
        draw.text((x,y),t,font=ImageFont.truetype('C:/Windows/Fonts/'+font,n),fill=c)
    accent='#c32845' if not mt else '#ad5900'
    label(60,34,'TOKA  /  RAIL     +     STUDY   0'+str(mt+1),23,accent)
    label(54,69,'電車線維修車' if mt else '軌道檢測車',46,font='msjhbd.ttc')
    label(1140,51,'CM-01    /    CONCEPT' if mt else 'TK-01    /    CONCEPT',29)
    label(1140,96,'13 BLOCKS    /    8 BLOCK CENTRES',19,'#547084')
    draw.line((60,147,1540,147),'#b6c4cc',2)
    def view(y,k,a,t,track):
        boxes=C.copy()
        if track:
            w(5,23,-22,-17,-113,113)
            w(4,24,-24,-22,-113,113)
            for z in range(-108,109,12):w(4,21,-17,-16.6,z,z+3)
            s(6,14,17,-17,-16,-113,113)
            w(3,14,-16.9,-16.8,-97,97)
        H,W=(460 if track else 340)*scale,1600*scale
        buf=np.full((H,W),-1e6,dtype='f')
        pix=np.zeros((H,W,4),dtype='uint8')
        ca,sa=np.cos(a),np.sin(a)
        ct,st=np.cos(t),np.sin(t)
        M=np.array([[sa,0,ca],[ca*st,-ct,-sa*st],[ca*ct,st,-sa*ct]])
        for c,x,X,l,L,z,Z in C:
            if B.get((c,x,X,l,L,z,Z)) in ('ext','hook'):continue
            origin=np.array([X,L,z])
            edges=np.diag([x-X,l-L,Z-z])
            if (c,x,X,l,L,z,Z) in T:
                pivot,angle=T[(c,x,X,l,L,z,Z)]
                co,si=np.cos(np.radians(angle)),np.sin(np.radians(angle))
                turn=np.array([[1,0,0],[0,co,si],[0,-si,co]])
                origin=turn @ (origin-pivot)+pivot
                edges=turn @ edges
            vectors=M @ edges*k*scale
            base=M@origin*k*scale+[W/2,H*(.626 if track else .59),0]
            for axis,shade in enumerate([.88,1,.73]):
                A=np.delete(vectors,axis,1)
                if abs(np.linalg.det(A[:2]))<1e-6:continue
                pts=np.array([base,base+A[:,0],base+A[:,1],base+A.sum(1)])
                i,j=np.maximum(0,np.floor(pts.min(0)[:2]).astype(int))
                I,J=np.minimum([W,H],np.ceil(pts.max(0)[:2]).astype(int)+1)
                if I<=i or J<=j:continue
                v,u=np.ogrid[j:J,i:I]
                B=np.linalg.inv(A[:2])
                q,r=u-base[0],v-base[1]
                f=B[0,0]*q+B[0,1]*r
                g=B[1,0]*q+B[1,1]*r
                d=base[2]+A[2,0]*f+A[2,1]*g
                section=buf[j:J,i:I]
                mask=(f>=-1e-7)&(g>=-1e-7)&(f<=1.000001)&(g<=1.000001)&(d>=section-.001)
                section[mask]=d[mask]
                pix[j:J,i:I][mask]=[int(n*shade) for n in bytes.fromhex(colors[c])]+[255]
        layer=Image.fromarray(pix).resize((1600,H//scale),Image.Resampling.LANCZOS)
        img.paste(layer,(0,y),layer)
        C[:]=boxes
    view(149,5.78,.52,.155,True)
    draw.line((60,613,1540,613),'#b6c4cc',2)
    label(60,637,'SIDE   /   01',18,accent)
    view(564,3.18,0,0,False)
    img.save(out/('catenary.png' if mt else 'trackcheck.png'))

def check(mt):
    for state in range(4):
        build(mt,state)
        assert all(-24<=x<X<=24 and -16<=y<Y<=48 and -104<=z<Z<=104 for _,x,X,y,Y,z,Z in C)
    build(mt)
    print(mt,len(C),max(p[2] for p in C)/8,1+max(p[4] for p in C)/16)
    for name in ['LEFT25','RIGHT25','LEFT32','RIGHT32','UP','DOWN','UP1','DOWN1']:
        path=np.loadtxt(out/(name+'.csv'),delimiter=',')
        x,y,z,dx,dz,deg,cx,cy,cz=path.T
        worst=0
        if 'LEFT' in name or 'RIGHT' in name:
            for f,width in [(5.875,23/16),(6.5,.5)]:
                for F in [-f,f]:
                    for R in [-width,width]:
                        a=x+dx*F-dz*R
                        b=z+dz*F+dx*R
                        idx=np.arange(120,len(x)-120,3)
                        near=idx[:,None]+np.arange(-118,119)
                        dist=(a[idx,None]-cx[near])**2+(b[idx,None]-cz[near])**2
                        worst=max(worst,np.sqrt(dist.min(1).max()))
        else:
            for _,_,_,_,Y,l,L in C:
                if Y<20:continue
                for f in (l/16,L/16,-l/16,-L/16):
                    t=np.radians(deg)
                    pos=z+f*np.cos(t)-Y/16*np.sin(t)
                    top=y+1+f*np.sin(t)+Y/16*np.cos(t)
                    worst=max(worst,(top-np.interp(pos,cz,cy)).max())
        print(name,round(worst,3))
    render(mt)
if __name__ == '__main__':
    for mt in (False,True):check(mt)

