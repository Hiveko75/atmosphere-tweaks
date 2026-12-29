"""Draws the haze shader with a software OpenGL renderer and compares what comes out with values worked out by hand.

Run from the repository's folder: python3 tools/haze_shader_test.py <path to the Minecraft 26.4.1 client jar>
Needs moderngl and numpy and an EGL software renderer (llvmpipe). The game's shader includes are read from the jar.
"""
from test_support import Checks, read_source, require, uniform_blocks
import moderngl, numpy as np, struct, math, re, sys, zipfile
CORE = "src/main/resources/assets/atmosphere-tweaks/shaders/core"
W=H=512
jar=zipfile.ZipFile(sys.argv[1])
def source(ext):
    def include(text):
        return re.sub(r'#include <([^:>]+):([^>]+)>', lambda m: include(jar.read(f'assets/{m.group(1)}/shaders/include/{m.group(2)}').decode()), text)
    return include(read_source(f"{CORE}/haze.{ext}", CORE))
ctx=moderngl.create_standalone_context(backend='egl')
vs=source('vsh').replace('gl_InstanceIndex','gl_InstanceID').replace('gl_VertexIndex','gl_VertexID')
fs=source('fsh')
prog=ctx.program(vertex_shader=vs,fragment_shader=fs)
fbo=ctx.framebuffer([ctx.texture((W,H),4,dtype='f4')])
lm=np.zeros((16,16,4),'f4')
for sky_level in range(16):
    for block_level in range(16):
        lm[sky_level, block_level] = (block_level / 15, sky_level / 15, 1, 1)
lmt=ctx.texture((16,16),4,lm.tobytes(),dtype='f4'); lmt.filter=(moderngl.LINEAR,moderngl.LINEAR); lmt.repeat_x=lmt.repeat_y=False
white=ctx.texture((4,4),4,np.ones((4,4,4),'f4').tobytes(),dtype='f4')
def persp(fov,near,far):
    f=1/math.tan(fov/2); m=np.zeros((4,4),'f4')
    m[0,0]=f; m[1,1]=f; m[2,2]=(far+near)/(near-far); m[2,3]=2*far*near/(near-far); m[3,2]=-1
    return m
P=persp(math.radians(70),0.05,400)
NOW=1000.0   # the time in ticks; a puff carries the time of its birth
def view(origin,partial): b=np.eye(4,dtype='f4').tobytes()+struct.pack('4f',*origin,partial)+struct.pack('4f',NOW,0,0,0)+struct.pack('4i',0,2**31-1,0,0); require(len(b)==112, 'len(b)==112'); return b
def fog(color,es,ee,rs,rain_end): return struct.pack('4f',*color)+struct.pack('6f',es,ee,rs,rain_end,0,0)+b'\0'*8
def puff(place,age,vel,size,rgb,biome,block,sky,aspect=1.0,life=120.0): return struct.pack('16f',*place,NOW-age,*vel,size,*rgb,biome,block*16,sky*16,aspect,life)
NOFOG=fog((1,0,0,1),1e6,2e6,1e6,2e6)
def draw(puffs,v=None,fogb=NOFOG):
    v=v or view((0,0,0),0.0)
    data=b''.join(puffs); data+=b'\0'*(16384-len(data))
    data_by_name = {"HazeView": v, "HazeSpawns": data, "Fog": fogb, "Projection": P.T.tobytes()}
    with uniform_blocks(ctx, prog, data_by_name):
        white.use(0)
        lmt.use(1)
        prog["Sampler0"].value = 0
        prog["Sampler2"].value = 1
        fbo.use()
        fbo.clear(0, 0, 0, 0)
        ctx.disable(moderngl.DEPTH_TEST | moderngl.BLEND)
        ctx.vertex_array(prog, []).render(moderngl.TRIANGLE_STRIP, vertices=4, instances=len(puffs))
        return np.frombuffer(fbo.read(components=4, dtype="f4"), "f4").reshape(H, W, 4)


def box(img):
    ys,xs=np.nonzero(img[...,3]>0); 
    return None if len(xs)==0 else (xs.min(),xs.max()+1,ys.min(),ys.max()+1)
def px(p): c=P@np.array([*p,1],'f4'); return ((c[0]/c[3]*0.5+0.5)*W,(c[1]/c[3]*0.5+0.5)*H)
BASE={0:0.16*1.8,1:0.16*1.667,2:0.16*1.25,3:0.16*1.54,4:0.16*1.2,5:0.18,6:0.16*1.3,7:0.16*1.4,8:0.16*1.23,9:0.16,10:0.16}
FACT={0:1.6024,1:1.4005,2:1.0,3:1.3522,4:1.4033,5:2.0,6:1.7,7:1,8:1,9:1,10:1}
NEAR={2:1.5163}; FAR={2:156.25,4:8445.64}; LIM={2:15,4:110.28,6:40,7:40,8:40,9:40,10:40}
def strength(p,age,k,life=120):
    x,y,z=p; d=math.sqrt(x*x+y*y+z*z)
    if abs(y)>=LIM.get(k,150) or d<3: return 0
    q=math.exp(-2*(abs(x)+abs(z))/NEAR.get(k,10)); f2=x*x+z*z; far=FAR.get(k,15625)
    fd=(far-f2)/(far-1) if f2<=far else 0
    def ss(a,b,t): t=min(max((t-a)/(b-a),0),1); return t*t*(3-2*t)
    s=min(max((1-q)/(1+q)*fd*BASE[k]*ss(0,10,age)*min(max((life-age)/40,0),1)*FACT[k],0),1)*ss(3,6,d)
    if k<=5: s*=0.85   # the Nether's and the End's puffs: 85 % of the pack's opacity
    return 0 if s<0.01 else s
def alpha(img):
    b=box(img); return 0 if b is None else float(img[(b[2]+b[3])//2,(b[0]+b[1])//2,3])


def check_strength(check):
    # every biome number at three places and three ages: the strength
    for k in range(11):
        for place in ((0.0,0.0,-20.0),(3.0,1.0,-8.0),(-2.0,-1.0,-5.0)):
            for age in (5.0,60.0,100.0):
                a=alpha(draw([puff(place,age,(0,0,0),3.0,(1,1,1),k,15,15)])); e=strength(place,age,k)
                check(f'strength biome {k} at {place} age {age}',abs(a-e)<2e-4,(round(a,4),round(e,4)))


def check_geometry(check, place):
    # place and size: the drawn part is the picture's filled area, turned by the roll
    img=draw([puff(place,60.0,(0,0,0),5.1,(1,1,1),5,15,15)]); b=box(img)
    roll=0.001+0.001*60; c,s=math.cos(roll),math.sin(roll)
    corners=[]
    for u,v in ((49/512,63/512),(452/512,63/512),(49/512,451/512),(452/512,451/512)):
        ox,oy=u*2-1,1-v*2; corners.append(px((place[0]+(ox*c-oy*s)*5.1,place[1]+(ox*s+oy*c)*5.1,place[2])))
    ex=(min(x for x,y in corners),max(x for x,y in corners),min(y for x,y in corners),max(y for x,y in corners))
    check('place and size with roll',all(abs(b[i]-ex[i])<1.5 for i in range(4)),(b,[round(v,1) for v in ex]))
    # mist: 0.4 of the height
    img=draw([puff(place,60.0,(0,0,0),3.0,(1,1,1),6,15,15,aspect=0.4)]); bm=box(img)
    img=draw([puff(place,60.0,(0,0,0),3.0,(1,1,1),6,15,15)]); bf=box(img)
    check('mist is 0.4 as high',abs((bm[3]-bm[2])/(bf[3]-bf[2])-0.4)<0.03 and abs((bm[1]-bm[0])-(bf[1]-bf[0]))<=3,(bm,bf))
    # not drawn: too close, beyond the height limit, beyond the far limit, dead, not yet born
    check('closer than 3 blocks: nothing',box(draw([puff((0,0,-2.9),60,(0,0,0),3,(1,1,1),0,15,15)])) is None)
    check('warped forest 15 blocks above: nothing',box(draw([puff((0,15.0,-5),60,(0,0,0),3,(1,1,1),2,15,15)],view((0,0,0),0))) is None)
    check('warped forest 13 blocks away: nothing',box(draw([puff((0,0,-13),60,(0,0,0),3,(1,1,1),2,15,15)])) is None)
    check('after its life: nothing',box(draw([puff(place,120.0,(0,0,0),3,(1,1,1),0,15,15)])) is None)
    # speed, the packet's origin and the part of a tick
    a=alpha(draw([puff((0,0,-10),59.5,(0,0,-0.1),3,(1,1,1),0,15,15)],view((1.0,0.5,-2.0),0.5))); e=strength((1.0,0.5,-18.0),60.0,0)
    check('speed, origin and partial tick',abs(a-e)<2e-4,(round(a,4),round(e,4)))
    a=alpha(draw([puff(place,4.5,(0,0,0),3,(1,1,1),0,15,15)],view((0,0,0),0.5))); e=strength(place,5.0,0)
    check('partial tick in the fade-in',abs(a-e)<2e-4,(round(a,4),round(e,4)))


def check_lighting(check, place):
    # colour and light
    img=draw([puff(place,60.0,(0,0,0),3,(0.8,0.6,0.4),0,9,3)]); b=box(img); cpx=img[(b[2]+b[3])//2,(b[0]+b[1])//2]
    check('colour times light',abs(cpx[0]-0.8*9/15)<0.02 and abs(cpx[1]-0.6*3/15)<0.02 and abs(cpx[2]-0.4)<0.01,[round(float(v),3) for v in cpx])
    # the End's puffs take three tenths of the sky's part of the light (an End flash), every other puff all of it
    img=draw([puff(place,60.0,(0,0,0),3,(0.8,0.6,0.4),5,9,15)]); b=box(img); cpx=img[(b[2]+b[3])//2,(b[0]+b[1])//2]
    check('End puff: 0.3 of the sky light',abs(cpx[0]-0.8*9/15)<0.02 and abs(cpx[1]-0.6*0.3)<0.02 and abs(cpx[2]-0.4)<0.01,[round(float(v),3) for v in cpx])
    img=draw([puff(place,60.0,(0,0,0),3,(0.8,0.6,0.4),5,9,0)]); b=box(img); cpx=img[(b[2]+b[3])//2,(b[0]+b[1])//2]
    check('End puff without sky light: unchanged',abs(cpx[0]-0.8*9/15)<0.02 and abs(cpx[1])<0.02 and abs(cpx[2]-0.4)<0.01,[round(float(v),3) for v in cpx])
    for other in (0,4,6,10):
        img=draw([puff(place,60.0,(0,0,0),3,(0.8,0.6,0.4),other,9,15)]); b=box(img); cpx=img[(b[2]+b[3])//2,(b[0]+b[1])//2]
        check(f'haze {other}: all of the sky light',abs(cpx[1]-0.6)<0.02,[round(float(v),3) for v in cpx])


def check_fog_and_layers(check, place):
    # fog: half way between start and end, the colour is half fog colour; the strength is kept
    img=draw([puff(place,60.0,(0,0,0),3,(1,1,1),0,15,15)],fogb=fog((0.2,0.4,0.6,1),10,30,1e6,2e6)); b=box(img); cpx=img[(b[2]+b[3])//2,(b[0]+b[1])//2]
    check('fog',abs(cpx[0]-0.6)<0.02 and abs(cpx[1]-0.7)<0.02 and abs(cpx[2]-0.8)<0.02 and abs(cpx[3]-strength(place,60,0))<2e-4,[round(float(v),3) for v in cpx])
    # several puffs in one call
    img=draw([puff((-8,0,-20),60,(0,0,0),1,(1,0,0),5,15,15),puff((8,0,-20),60,(0,0,0),1,(0,1,0),5,15,15),puff((0,6,-20),60,(0,0,0),1,(0,0,1),5,15,15)])
    # these are End puffs: the middle one's green is the sky's part of the test light, of which they take 0.3
    check('three puffs, three colours',(img[...,0]>0.5).any() and (img[...,1]>0.25).any() and (img[...,2]>0.5).any())


def main():
    checks = Checks()
    place = (0.0, 0.0, -20.0)
    check_strength(checks.check)
    check_geometry(checks.check, place)
    check_lighting(checks.check, place)
    check_fog_and_layers(checks.check, place)
    checks.finish()


if __name__ == "__main__":
    main()
