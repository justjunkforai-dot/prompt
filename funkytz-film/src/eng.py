"""Loom: accumulation renderer. Each frame averages N jittered passes: time (motion blur), lens (DOF), pixel (AA), key light (area shadow), sky direction (ambient occlusion)."""
import os,sys,math
os.environ.setdefault('LP_NUM_THREADS','1')
sys.path.insert(0,'/tmp/claude-0/s/605899061506/scratchpad/bl')
import numpy as np,moderngl,cv2
from fz import load as fzload
cv2.setNumThreads(1)
S='/tmp/claude-0/s/605899061506/scratchpad';A=S+'/assets';T=S+'/tex'
def hx(s):  # sRGB hex -> linear
    c=np.array([int(s[i:i+2],16) for i in (1,3,5)])/255.;return tuple(np.where(c<=.04045,c/12.92,((c+.055)/1.055)**2.4))
ORANGE,CREAM,BLACK,TEAL,MAROON,RED,PINK,GOLD=map(hx,('#ff5414','#f1eadb','#0d0b0a','#14a8b5','#8e1431','#d3121d','#f27fb4','#f0a53a'))
def lin(a):a=np.asarray(a,'f4');return np.where(a<=.04045,a/12.92,((a+.055)/1.055)**2.4).astype('f4')
def srgb(a):a=np.clip(a,0,1);return np.where(a<=.0031308,a*12.92,1.055*np.power(a,1/2.4)-.055).astype('f4')
# ---------- maths ----------
def nz(v):v=np.asarray(v,'f8');return v/(np.linalg.norm(v)+1e-12)
def look(eye,tgt,up=(0,1,0)):
    f=nz(np.subtract(tgt,eye));r=nz(np.cross(f,up));u=np.cross(r,f);m=np.eye(4);m[0,:3]=r;m[1,:3]=u;m[2,:3]=-f;m[:3,3]=-m[:3,:3]@np.asarray(eye,'f8');return m
def persp(fov,asp,n,f,sx=0,sy=0):
    t=math.tan(math.radians(fov)/2);m=np.zeros((4,4));m[0,0]=1/(t*asp);m[1,1]=1/t;m[0,2]=sx;m[1,2]=sy;m[2,2]=-(f+n)/(f-n);m[2,3]=-2*f*n/(f-n);m[3,2]=-1;return m
def ortho(w,h,n,f):m=np.eye(4);m[0,0]=1/w;m[1,1]=1/h;m[2,2]=-2/(f-n);m[2,3]=-(f+n)/(f-n);return m
def tr(x=0,y=0,z=0):m=np.eye(4);m[:3,3]=(x,y,z);return m
def sc(x,y=None,z=None):y=x if y is None else y;z=x if z is None else z;return np.diag([x,y,z,1.])
def rot(ax,a):
    x,y,z=nz(ax);c,s=math.cos(a),math.sin(a);C=1-c;m=np.eye(4)
    m[:3,:3]=[[c+x*x*C,x*y*C-z*s,x*z*C+y*s],[y*x*C+z*s,c+y*y*C,y*z*C-x*s],[z*x*C-y*s,z*y*C+x*s,c+z*z*C]];return m
rx=lambda a:rot((1,0,0),a);ry=lambda a:rot((0,1,0),a);rz=lambda a:rot((0,0,1),a)
# ---------- easing ----------
cl=lambda x,a=0.,b=1.:max(a,min(b,x))
def ss(a,b,x):x=cl((x-a)/(b-a));return x*x*(3-2*x)
def pr(a,b,x):return cl((x-a)/(b-a))
def eo(x,p=3):x=cl(x);return 1-(1-x)**p
def ei(x,p=3):return cl(x)**p
def eio(x,p=3):x=cl(x);return .5*(2*x)**p if x<.5 else 1-.5*(2-2*x)**p
def expo(x):x=cl(x);return 1-2**(-10*x)*(1-x)
def spring(x,f=3.,d=5.):return 1-math.exp(-d*x)*math.cos(2*math.pi*f*x) if x>0 else 0.
def mix(a,b,t):return np.asarray(a)*(1-t)+np.asarray(b)*t
def keys(t,ks,e=eio):
    """ks: [(time,value[,ease])]"""
    if t<=ks[0][0]:return np.asarray(ks[0][1],'f8')
    for a,b in zip(ks,ks[1:]):
        if t<b[0]:return mix(np.asarray(a[1],'f8'),np.asarray(b[1],'f8'),(b[2] if len(b)>2 else e)((t-a[0])/(b[0]-a[0])))
    return np.asarray(ks[-1][1],'f8')
def hash1(n):n=math.sin(n*127.1+11.7)*43758.5453;return n-math.floor(n)
def noise1(x,s=0):i=math.floor(x);f=x-i;f=f*f*(3-2*f);return (hash1(i+s*57.)*(1-f)+hash1(i+1+s*57.)*f)*2-1
# ---------- environment ----------
def make_env(name,boxes,amb=(.02,.02,.025),grad=None):
    """boxes: (dir, half-width deg, half-height deg, softness deg, rgb)"""
    f=f'{T}/env_{name}.npz'
    if os.path.exists(f):z=np.load(f);return [z[k] for k in sorted(z.files)]
    W,H=512,256
    def dirs(w,h):
        th=(np.arange(h)+.5)/h*np.pi;ph=(np.arange(w)+.5)/w*2*np.pi;ph,th=np.meshgrid(ph,th);return np.stack([np.sin(th)*np.sin(ph),np.cos(th),np.sin(th)*np.cos(ph)],-1),np.sin(th)
    d,st=dirs(W,H);e=np.ones((H,W,3))*np.array(amb)
    if grad is not None:u=(d[...,1:2]*.5+.5);e=e+np.array(grad[0])*(1-u)**2+np.array(grad[1])*u**2
    for c,w,h,s,col in boxes:
        c=nz(c);up=np.array([0,1,0]) if abs(c[1])<.95 else np.array([0,0,1]);r=nz(np.cross(up,c));u=np.cross(c,r)
        z=d@c;x=np.degrees(np.arctan2(d@r,z));y=np.degrees(np.arctan2(d@u,z))
        k=np.clip((w-np.abs(x))/s+.5,0,1)*np.clip((h-np.abs(y))/s+.5,0,1)*(z>0);k=k*k*(3-2*k);e+=k[...,None]*np.array(col)
    lv=[e.astype('f4')];sm=cv2.resize(e,(128,64),interpolation=cv2.INTER_AREA);sd,sst=dirs(128,64);sv=sd.reshape(-1,3);sw=sst.reshape(-1);SV=sv.T.astype('f4');SW=sw.astype('f4');S3=sm.reshape(-1,3).astype('f4')
    for i,(w,p) in enumerate([(256,900),(128,160),(64,34),(32,9)]):
        dd,_=dirs(w,w//2);o=np.concatenate([(lambda k:(k@S3)/k.sum(1,keepdims=True))(np.clip(q@SV,0,1)**p*SW) for q in np.array_split(dd.reshape(-1,3).astype('f4'),max(1,w*w//2//1024))]);lv.append(o.reshape(w//2,w,3).astype('f4'))
    dd,_=dirs(32,16);k=np.clip(dd.reshape(-1,3)@sv.T,0,1)*sw;o=(k@sm.reshape(-1,3))/k.sum(1,keepdims=True);lv.append(o.reshape(16,32,3).astype('f4'))
    np.savez(f,**{f'l{i}':a for i,a in enumerate(lv)});return lv
ENVS=dict(
 dark=dict(boxes=[((-.5,.75,.35),70,3.5,3,(9,9,9.5)),((.9,.15,-.3),5,60,4,(7,7,7.6)),((-.9,-.05,-.5),3,50,4,(5,3,1.8)),((.1,-1,.2),25,6,8,(.5,.35,.25)),((.2,.4,1),18,2,2,(3,3,3))],amb=(.012,.012,.015)),
 studio=dict(boxes=[((-.6,.7,.6),30,22,14,(4.2,4.1,4.)),((.9,.3,.4),14,40,12,(1.6,1.65,1.8)),((0,1,-.4),50,14,10,(2.,2.,2.)),((0,.1,-1),60,30,20,(.8,.8,.85))],amb=(.30,.295,.29)),
 hot=dict(boxes=[((-.7,.6,.5),24,24,12,(4.5,4.1,3.6)),((.9,.2,-.4),10,45,8,(6,2.2,.7)),((-.8,0,-.7),10,45,8,(5,1.6,.5)),((0,1,0),40,30,20,(1.,.9,.8))],amb=(.12,.09,.08)),
)
# ---------- shaders ----------
COMMON='''#version 330
#define PI 3.14159265
uniform sampler2D uEnv,uIrr;
vec2 eq(vec3 d){return vec2(fract(atan(d.x,d.z)/(2.*PI)),acos(clamp(d.y,-1.,1.))/PI);}
vec3 envS(vec3 d,float r){return textureLod(uEnv,eq(d),clamp(sqrt(r)*4.6-.3,0.,4.)).rgb;}
vec3 envD(vec3 d){return textureLod(uIrr,eq(d),0.).rgb;}
float h21(vec2 p){p=fract(p*vec2(123.34,456.21));p+=dot(p,p+45.32);return fract(p.x*p.y);}
float vn(vec2 p){vec2 i=floor(p),f=fract(p);f=f*f*(3.-2.*f);return mix(mix(h21(i),h21(i+vec2(1,0)),f.x),mix(h21(i+vec2(0,1)),h21(i+vec2(1,1)),f.x),f.y);}
float fbm(vec2 p){float a=.5,s=0.;for(int i=0;i<4;i++){s+=a*vn(p);p=p*2.03+17.1;a*=.5;}return s;}
'''
VS='''#version 330
in vec3 p;in vec3 n;in vec2 u;in vec4 e;in float k;
#ifdef MODES
in vec3 q0,q1,q2,q3;uniform vec4 uMode;uniform float uMMax;
#endif
#ifdef INST
in vec4 m0,m1,m2;in vec4 ic;out vec4 IC;
#endif
uniform mat4 uM,uVP;uniform vec4 uBend;uniform float uTime;
out vec3 N,P,O;out vec2 U;out vec4 X;flat out float K;
#include DEF
void main(){vec3 q=p,m=n;
#ifdef MODES
q+=(q0*uMode.x+q1*uMode.y+q2*uMode.z+q3*uMode.w)*uMMax;
#endif
O=q;
#ifdef DEFORM
deform(q,m);
#endif
mat4 M=uM;
#ifdef INST
mat4 I=transpose(mat4(m0,m1,m2,vec4(0,0,0,1)));M=uM*I;IC=ic;
#endif
vec4 w=M*vec4(q,1);P=w.xyz;N=mat3(M)*m;U=u;X=e;K=k;gl_Position=uVP*w;}'''
FS=COMMON+'''
in vec3 N,P,O;in vec2 U;in vec4 X;flat in float K;out vec4 o;
#ifdef INST
in vec4 IC;
#endif
uniform vec3 uCam,uBase,uKeyDir,uKeyPos,uKeyCol,uSkyDir,uFogCol,uEmit,uRim,uRimDir;uniform float uRough,uMetal,uSheen,uAmb,uSky,uFog,uFog0,uTime,uGloss,uWeaveS,uWeaveN,uAlpha,uSpec,uSpot,uAOp;
uniform mat4 uLVP,uSVP;uniform sampler2DShadow uShK,uShS;uniform sampler2D uTex,uTexB,uWeave;uniform vec4 uPrint;uniform float uSide,uShJ,uClean;uniform vec4 uP0,uP1;
float shj(sampler2DShadow s,mat4 m,vec3 p,float b,float r){vec4 q=m*vec4(p,1);vec3 c=q.xyz/q.w*.5+.5;vec2 g=gl_FragCoord.xy+fract(uKeyPos.xy*91.7)*733.;float h=fract(sin(dot(g,vec2(12.9898,78.233)))*43758.5453),k=fract(sin(dot(g,vec2(39.346,11.135)))*24634.6345);c.xy+=sqrt(h)*r*vec2(cos(k*6.2832),sin(k*6.2832));if(any(lessThan(c.xy,vec2(.002)))||any(greaterThan(c.xy,vec2(.998)))||c.z>1.)return 1.;return texture(s,vec3(c.xy,c.z-b));}
float sh(sampler2DShadow s,mat4 m,vec3 p,float b){vec4 q=m*vec4(p,1);vec3 c=q.xyz/q.w*.5+.5;if(any(lessThan(c.xy,vec2(.002)))||any(greaterThan(c.xy,vec2(.998)))||c.z>1.)return 1.;return texture(s,vec3(c.xy,c.z-b));}
vec3 bump(vec3 n,vec3 p,vec2 uv,vec3 t){vec3 dp=dFdx(p),dq=dFdy(p);vec2 du=dFdx(uv),dv=dFdy(uv);vec3 a=cross(dq,n),b=cross(n,dp);vec3 T=a*du.x+b*dv.x,B=a*du.y+b*dv.y;float s=inversesqrt(max(max(dot(T,T),dot(B,B)),1e-20));return normalize(T*s*t.x+B*s*t.y+n*t.z);}
struct Mat{vec3 base;float rough;float metal;float sheen;vec3 n;float ao;vec3 emit;float a;};
#include MAT
void main(){Mat m;m.base=uBase;m.rough=uRough;m.metal=uMetal;m.sheen=uSheen;m.n=normalize(N)*(gl_FrontFacing?1.:-1.);m.ao=1.;m.emit=uEmit;m.a=uAlpha;
#ifdef INST
m.base*=IC.rgb;
#endif
mat_(m);if(m.a<.004)discard;
vec3 v=normalize(uCam-P),n=m.n;float nv=max(dot(n,v),.001);
vec3 kd=normalize(uKeyPos-P);float att=1.;if(uSpot<.5)kd=uKeyDir;
float nl=max(dot(n,kd),0.),b=.0012+.004*(1.-nl);float ks=uShJ>0.?shj(uShK,uLVP,P,b*.6,uShJ):sh(uShK,uLVP,P+normalize(N)*0.,b*.6);
vec3 F0=mix(vec3(.04*uSpec),m.base,m.metal),dif=m.base*(1.-m.metal);
float a=max(m.rough*m.rough,.002);vec3 h=normalize(v+kd);float nh=max(dot(n,h),0.);float d=nh*nh*(a*a-1.)+1.;float D=a*a/(PI*d*d),k2=a*.5;float G=1./((nl*(1.-k2)+k2)*(nv*(1.-k2)+k2)*4.+1e-4);vec3 F=F0+(1.-F0)*pow(1.-max(dot(h,v),0.),5.);
vec3 c=(dif+F*min(D*G,60.)*(1.-.9*m.sheen))*uKeyCol*nl*ks;
float sv=sh(uShS,uSVP,P,.004);vec3 irr=envD(n);vec3 sk=envD(uSkyDir)*max(dot(n,uSkyDir),0.)*2.*sv;
float ao=pow(m.ao,uAOp);c+=dif*mix(irr*ao,sk*mix(1.,ao,.5),uSky)*uAmb;
vec3 Fe=F0+(max(vec3(1.-m.rough),F0)-F0)*pow(1.-nv,5.);c+=envS(reflect(-v,n),m.rough)*Fe*ao*mix(1.,.55+.45*sv,.8)*uAmb*(1.-.8*m.sheen)*(uSpec>0.?1.:0.);
c+=m.sheen*pow(1.-nv,3.)*(irr*uAmb*ao+uKeyCol*(.25+.75*nl)*ks*.35)*mix(vec3(1),m.base+.15,.6);
c+=uRim*pow(1.-nv,2.5)*max(dot(n,uRimDir)*.7+.3,0.)*mix(vec3(1),m.base+.1,.5)*ao;
c+=m.emit;float ds=length(uCam-P);float f=1.-exp(-max(ds-uFog0,0.)*uFog);c=mix(c,uFogCol,f);o=vec4(c*m.a,m.a);}'''
MATS=dict(
 plain='void mat_(inout Mat m){m.ao=1.;}',
 ao='void mat_(inout Mat m){m.ao=X.r;}',
 # woven ground with macro yarns
 weave='''void mat_(inout Mat m){vec2 q=U*uWeaveS;vec4 w=texture(uWeave,q);vec4 w2=texture(uWeave,q*.13+.37);float fz=fbm(U*uWeaveS*6.);m.n=bump(m.n,P,U,normalize(vec3((w.xy*2.-1.)*uWeaveN,1.)));m.ao=mix(1.,w.z,.85)*X.r;m.base*=mix(.62,1.25,w.z)*(.85+.3*fz)*(.9+.2*w2.w);}''',
 # garment with a print on its front or back piece. uPrint: centre xy, size wh in metres; uP0.x print on, .y gloss, .z glow, .w tex fades to B
 garment='''void mat_(inout Mat m){vec4 w=texture(uWeave,U*uWeaveS);vec3 nn=normalize(vec3((w.xy*2.-1.)*uWeaveN,1.));m.ao=X.r*mix(1.,w.z,.35);m.base*=mix(.8,1.12,w.z);
 float hem=min(X.g,X.b);float st=smoothstep(.5,.0,abs(X.g-.62)*60.)*step(.35,fract((U.x+U.y)*180.));m.base*=1.-.0*st;
 bool side=(K>.5)==(uSide>.5);vec2 q=(U-uPrint.xy)/uPrint.zw;if(uSide>.5)q.x=-q.x;q+=.5;q.y=1.-q.y;
 if(side&&uP0.x>0.&&all(greaterThan(q,vec2(0)))&&all(lessThan(q,vec2(1)))&&gl_FrontFacing){vec4 t=texture(uTex,q);if(uP0.w>0.)t=mix(t,texture(uTexB,q),uP0.w);float a=t.a*uP0.x;m.base=mix(m.base,t.rgb*mix(.86,1.04,w.z),a);m.rough=mix(m.rough,.55,a*uP0.y);m.sheen*=1.-a*.8;m.emit+=t.rgb*a*uP0.z;nn=mix(nn,vec3(0,0,1),a*.45);}
 m.n=bump(m.n,P,U,normalize(nn));if(!gl_FrontFacing){m.base*=.55;m.ao*=.6;}}''',
 # twisted thread: U.x around 0..1, U.y length
 thread='''void mat_(inout Mat m){float ph=(U.x*uP0.x+U.y*uP0.y);float s=fract(ph)-.5;float prof=1.-4.*s*s;float fb=vn(vec2(U.x*60.+U.y*uP0.y*20.,U.y*uP0.z));float d=-s*3.2;vec3 T=normalize(cross(m.n,normalize(dFdx(P)+1e-9)));m.n=bump(m.n,P,vec2(U.x,U.y*.2),normalize(vec3(d*.55+(fb-.5)*.7,d*.35,1.)));m.ao=mix(.25,1.,prof)*(.75+.5*fb);m.base*=(.7+.6*fb);}''',
 card='''void mat_(inout Mat m){vec4 t=texture(uTex,U);m.base=t.rgb*uBase;m.a=t.a*uAlpha;m.emit=t.rgb*uEmit;m.n=normalize(N)*(gl_FrontFacing?1.:-1.);}''',
)
FSQ='#version 330\nout vec2 v;void main(){v=vec2((gl_VertexID<<1)&2,gl_VertexID&2);gl_Position=vec4(v*2.-1.,0,1);}'
def r2(i,s=0):return ((.5+(i+1)*.7548776662466927+s*.37)%1,(.5+(i+1)*.5698402909980532+s*.71)%1)
def disc(a,b):
    a,b=2*a-1,2*b-1
    if a==0 and b==0:return 0.,0.
    if abs(a)>abs(b):r,ph=a,math.pi/4*b/a
    else:r,ph=b,math.pi/2-math.pi/4*a/b
    return r*math.cos(ph),r*math.sin(ph)
class Mesh:
    def __init__(s,E,p,n,idx,uv=None,ext=None,k=None,modes=None,mmax=0,dyn=False):
        s.E=E;N=len(p);uv=np.zeros((N,2)) if uv is None else uv;ext=np.ones((N,4)) if ext is None else ext;k=np.zeros(N) if k is None else k
        s.stat=[p,n,uv,ext,np.asarray(k).reshape(-1,1)];s.fmt='3f 3f 2f 4f 1f';s.names=['p','n','u','e','k'];s.modes=modes is not None;s.mmax=mmax
        if modes is not None:s.stat+=modes;s.fmt+=' 3f 3f 3f 3f';s.names+=['q0','q1','q2','q3']
        s.vb=E.ctx.buffer(np.hstack(s.stat).astype('f4').tobytes(),dynamic=dyn);s.ib=E.ctx.buffer(np.asarray(idx).astype('u4').tobytes());s.va={}
    def update(s,p,n,**kw):
        s.stat[0]=p;s.stat[1]=n
        if 'uv' in kw:s.stat[2]=kw['uv']
        if 'ext' in kw:s.stat[3]=kw['ext']
        s.vb.write(np.hstack(s.stat).astype('f4').tobytes())
    def get(s,prog,inst=None):
        key=(id(prog),id(inst))
        if key not in s.va:
            nm=[(f,n) for f,n in zip(s.fmt.split(),s.names)];fm=' '.join(f if n in prog else str(int(f[0])*4)+'x' for f,n in nm);c=[(s.vb,fm)+tuple(n for f,n in nm if n in prog)]
            if inst is not None:
                ns=['m0','m1','m2','ic'];c.append((inst,' '.join('4f' if n in prog else '16x' for n in ns)+'/i')+tuple(n for n in ns if n in prog))
            s.va[key]=s.E.ctx.vertex_array(prog,c,s.ib)
        return s.va[key]
class Eng:
    def __init__(s,W=1920,H=1080,sh=1536):
        s.ctx=c=moderngl.create_standalone_context(backend='egl');s.W,s.H=W,H
        s.col=c.texture((W,H),4,dtype='f2');s.fb=c.framebuffer([s.col],c.depth_renderbuffer((W,H)));s.acc=c.texture((W,H),4,dtype='f4');s.fba=c.framebuffer([s.acc])
        s.sh=sh;s.sk=c.depth_texture((sh,sh));s.ss=c.depth_texture((sh,sh))
        for t in (s.sk,s.ss):t.compare_func='<=';t.filter=(moderngl.LINEAR,moderngl.LINEAR)
        s.zw,s.zh=W//2,H//2;s.fz=c.framebuffer([c.renderbuffer((s.zw,s.zh),1)],c.depth_renderbuffer((s.zw,s.zh)));s.fsk=c.framebuffer(depth_attachment=s.sk);s.fss=c.framebuffer(depth_attachment=s.ss)
        s.add=c.program(vertex_shader=FSQ,fragment_shader='#version 330\nin vec2 v;out vec4 o;uniform sampler2D t;uniform float w;void main(){vec4 c=texelFetch(t,ivec2(gl_FragCoord.xy),0);o=vec4(min(c.rgb,vec3(40.)),c.a)*w;}');s.addva=c.vertex_array(s.add,[])
        s.progs={};s.texs={};s.envs={};s.white=c.texture((1,1),4,b'\xff'*4);s.weave('knit');s.q=None
        s.env('studio');s.defaults()
    def defaults(s):
        s.u=dict(uTime=0.,uKeyCol=(3.,2.95,2.85),uKeyPos=(-3,5,5),uKeyDir=nz((-3,5,5)),uSpot=0.,uAmb=1.,uSky=.55,uFog=0.,uFog0=0.,uFogCol=(0,0,0),uRim=(0,0,0),uRimDir=(0,0,-1),uAOp=1.)
        s.keyc=(0,0,0);s.keyr=3.;s.keysize=.6;s.skyr=None
    def env(s,name):
        if name not in s.envs:
            lv=make_env(name,**ENVS[name]);t=s.ctx.texture((512,256),3,dtype='f2');t.build_mipmaps(0,4)
            for i,a in enumerate(lv[:5]):t.write(a.astype('f2').tobytes(),level=i,alignment=1)
            t.filter=(moderngl.LINEAR_MIPMAP_LINEAR,moderngl.LINEAR);t.repeat_y=False;d=s.ctx.texture((32,16),3,lv[5].astype('f2').tobytes(),dtype='f2',alignment=1);d.filter=(moderngl.LINEAR,moderngl.LINEAR);d.repeat_y=False;s.envs[name]=(t,d,lv)
        s.ev=s.envs[name]
    def weave(s,name):
        if 'w_'+name not in s.texs:s.tex('w_'+name,np.load(f'{T}/w_{name}.npy'),srgb8=False)
        s.wv=s.texs['w_'+name]
    def tex(s,name,a=None,srgb8=True,mip=True,wrap=True,aniso=8):
        """upload RGBA uint8 (sRGB, straight alpha) -> linear half-float"""
        if a is None:return s.texs[name]
        h,w=a.shape[:2]
        if a.dtype==np.uint8 and srgb8:
            if not hasattr(s,'lut'):s.lut=lin(np.arange(256)/255.).astype('f2')
            b=np.empty((h,w,4),'f2');b[...,:3]=s.lut[a[...,:3]];b[...,3]=a[...,3]/255. if a.shape[2]==4 else 1.
        elif a.dtype==np.uint8:b=(a/255.).astype('f2')
        else:b=a.astype('f2')
        t=s.texs.get(name)
        if t is None or t.size!=(w,h):t=s.texs[name]=s.ctx.texture((w,h),4,dtype='f2')
        t.write(b.tobytes())
        if mip:t.build_mipmaps();t.filter=(moderngl.LINEAR_MIPMAP_LINEAR,moderngl.LINEAR)
        else:t.filter=(moderngl.LINEAR,moderngl.LINEAR)
        t.repeat_x=t.repeat_y=wrap;return t
    def prog(s,mat,modes=False,inst=False,deform=''):
        k=(mat,modes,inst,deform)
        if k not in s.progs:
            d=('#define MODES\n' if modes else '')+('#define INST\n' if inst else '')+('#define DEFORM\n' if deform else '')
            v=VS.replace('#version 330\n','#version 330\n'+d).replace('#include DEF',deform);f=FS.replace('#version 330\n','#version 330\n'+d).replace('#include MAT',MATS[mat])
            fd='#version 330\n'+('#ifdef X\n#endif\n')+'in vec2 U;uniform sampler2D uTex;uniform float uCut;void main(){if(uCut>0.&&texture(uTex,U).a<uCut)discard;}'
            s.progs[k]=(s.ctx.program(vertex_shader=v,fragment_shader=f),s.ctx.program(vertex_shader=v,fragment_shader=fd))
        return s.progs[k]
    @staticmethod
    def setu(p,d):
        for k,v in d.items():
            if k in p:
                if isinstance(v,np.ndarray) and v.shape==(4,4):p[k].write(v.T.astype('f4').tobytes())
                else:
                    try:p[k].value=v if isinstance(v,(int,float)) else tuple(float(x) for x in v)
                    except Exception as e:raise RuntimeError(f'{k}={v}: {e}')
    # draw list
    def draw(s,mesh,mat='plain',M=None,inst=None,ninst=-1,deform='',cast=True,blend=False,tex=None,texb=None,add=False,cut=0.,**u):
        s.dl.append((mesh,mat,np.eye(4) if M is None else M,inst,ninst,deform,cast,blend,tex,texb,add,cut,u))
    def cam(s,eye,tgt,up=(0,1,0),fov=35,focus=None,ap=0.,near=.02,far=200.,roll=0.,shift=(0,0)):
        s.c=dict(eye=np.asarray(eye,'f8'),tgt=np.asarray(tgt,'f8'),up=up,fov=fov,focus=focus,ap=ap,near=near,far=far,roll=roll,shift=shift)
    def _cam(s,i,N):
        c=s.c;px,py=r2(i,1);lx,ly=disc(*r2(i,2));e,t=c['eye'],c['tgt'];f=nz(t-e);r=nz(np.cross(f,c['up']));u=np.cross(r,f)
        if c['roll']:R=rot(f,c['roll'])[:3,:3];r,u=R@r,R@u
        fd=c['focus'] if c['focus'] is not None else np.linalg.norm(t-e);ox,oy=lx*c['ap'],ly*c['ap'];e2=e+r*ox+u*oy;asp=s.W/s.H;tn=math.tan(math.radians(c['fov'])/2)
        V=look(e2,e2+f,u);sx=-ox/(fd*tn*asp)+(2*px-1)/s.W+c['shift'][0];sy=-oy/(fd*tn)+(2*py-1)/s.H+c['shift'][1]
        s.V=V;return persp(c['fov'],asp,c['near'],c['far'],-0+(-sx)*-1,-0+(-sy)*-1)@V,e2
    def _pass(s,dep,VP,only_cast,**g):
        for mesh,mat,M,inst,ni,df,cast,blend,tex,texb,add,cut,u in s.dl:
            if dep and (blend or (only_cast and not cast)):continue
            p=s.prog(mat,mesh.modes,inst is not None,df)[1 if dep else 0]
            d=dict(uBase=(1,1,1),uRough=.8,uMetal=0.,uSheen=0.,uEmit=(0,0,0),uAlpha=1.,uSpec=1.,uWeaveS=30.,uWeaveN=.6,uPrint=(0,-.3,.4,.5),uSide=1.,uP0=(0,0,0,0),uP1=(0,0,0,0),uMode=(0,0,0,0),uMMax=mesh.mmax,uBend=(0,0,0,0),uCut=cut,uRib=0.,uSlv=(1.,0.),uCord=(.60,.55,.44),uTabP=(9.,9.),uShJ=0. if (cast or dep) else s.shj,uClean=s.cln);d.update(s.u);d.update(getattr(mesh,'uni',None) or {});d.update(g);d.update(u);d['uM']=M;d['uVP']=VP
            s.setu(p,d)
            tx=s.texs.get(tex,s.white) if tex else s.white;tx.use(0);(s.texs.get(texb or getattr(mesh,'tb',None),s.white) if (texb or getattr(mesh,'tb',None)) else s.white).use(1);s.wv.use(2);ev=s.envs[u['ENV']] if 'ENV' in u else s.ev;ev[0].use(3);ev[1].use(4);s.sk.use(5);s.ss.use(6)
            if not dep:
                s.setu(p,dict(uTex=0,uTexB=1,uWeave=2,uEnv=3,uIrr=4,uShK=5,uShS=6,uSDF=7));'sdf' in s.texs and s.texs['sdf'].use(7)
                if blend:s.ctx.enable(moderngl.BLEND);s.ctx.blend_func=(moderngl.ONE,moderngl.ONE if add else moderngl.ONE_MINUS_SRC_ALPHA);s.fb.depth_mask=False
            elif 'uTex' in p:p['uTex']=0
            va=mesh.get(p,inst);va.render(instances=ni if inst is not None else 1)
            if not dep and blend:s.ctx.disable(moderngl.BLEND);s.fb.depth_mask=True
    def frame(s,scene,t,N=16,shutter=.5,fps=30.,bg=(0,0,0),shadows=True):
        """scene(E,tt) fills draw list and camera; returns optional bg"""
        c=s.ctx;s.ft=t;s.fba.use();s.fba.clear();c.enable(moderngl.DEPTH_TEST)
        for i in range(N):
            tt=max(1e-6,t+((i+r2(i)[0])/N-.5)*shutter/fps);
            for c_ in getattr(scene,'CUTS',()):  # a hard cut never mixes two shots in one frame
                if (t<c_)!=(tt<c_):tt=c_+1e-4 if t>=c_ else c_-1e-4
            s.dl=[];s.under=None;s.over=None;s.si=i;b=scene(s,tt);b=bg if b is None else b;s.shj=getattr(scene,'SHJ',0.);s.cln=getattr(scene,'CLEAN',0.)
            l1,l2=disc(*r2(i,3));kd=nz(np.subtract(s.u['uKeyPos'],s.keyc));r=nz(np.cross(kd,(0.01,1,.02)));up=np.cross(r,kd)
            kp=np.asarray(s.u['uKeyPos'],'f8')+(r*l1+up*l2)*s.keysize;kd=nz(kp-s.keyc);D=np.linalg.norm(kp-np.asarray(s.keyc))
            if s.u['uSpot']>.5:LVP=persp(2*math.degrees(math.atan(s.keyr/D))+2,1,max(.1,D-s.keyr*3),D+s.keyr*4)@look(kp,s.keyc,up)
            else:LVP=ortho(s.keyr,s.keyr,-s.keyr*4,s.keyr*4)@look(kd*0+np.asarray(s.keyc)+kd*1e-3,s.keyc,up)
            z,ph=r2(i,4);z=z*.97+.03;q=math.sqrt(1-z*z);sd=nz((q*math.cos(ph*2*math.pi),z,q*math.sin(ph*2*math.pi)));R=s.skyr or s.keyr
            SVP=ortho(R,R,-R*4,R*4)@look(np.asarray(s.keyc)+sd*1e-3,s.keyc,(0,0,1) if abs(sd[1])>.98 else (0,1,0))
            if shadows and getattr(scene,'SHADOWS',True):
                c.polygon_offset=(1.5,3.)
                s.fsk.use();s.fsk.clear(depth=1.);s._pass(True,LVP,True)
                s.fss.use();s.fss.clear(depth=1.);s._pass(True,SVP,True);c.polygon_offset=(0,0)
            elif i==0:
                for f in(s.fsk,s.fss):f.use();f.clear(depth=1.)
            VP,e2=s._cam(i,N);s.VP=VP;s.fb.use();s.fb.clear(*b,1.,depth=1.)
            if s.under:s.under(s,VP)
            s._pass(False,VP,False,uCam=e2,uKeyDir=kd,uKeyPos=kp,uSkyDir=sd,uLVP=LVP,uSVP=SVP)
            if s.over:s.over(s,VP)
            s.fba.use();c.disable(moderngl.DEPTH_TEST);c.enable(moderngl.BLEND);c.blend_func=(moderngl.ONE,moderngl.ONE);s.col.use(0);s.add['w']=1./N;s.addva.render(vertices=3);c.disable(moderngl.BLEND);c.enable(moderngl.DEPTH_TEST)
        a=np.frombuffer(s.fba.read(components=4,dtype='f4'),'f4').reshape(s.H,s.W,4)[::-1,:,:3].copy()
        if s.c['ap']>0 and getattr(scene,'COC',True) and N>4:a=s.soften(a,N)
        return a
    def soften(s,a,N):
        """fills the gaps between lens samples: blur by the sample spacing of each pixel's circle of confusion"""
        c=s.c;q=dict(c);s.c=dict(c,ap=0.);VP,_=s._cam(0,1);s.c=c;s.fz.use();s.fz.clear(0,0,0,0,depth=1.);s._pass(True,VP,False);z=np.frombuffer(s.fz.read(components=1,attachment=-1,dtype='f4'),'f4').reshape(s.zh,s.zw)[::-1]*2-1
        n,f=c['near'],c['far'];d=2*f*n/(f+n-z*(f-n));fd=c['focus'] if c['focus'] is not None else np.linalg.norm(c['tgt']-c['eye']);r=c['ap']*np.abs(d-fd)/(fd*d)/math.tan(math.radians(c['fov'])/2)*s.H/2  # px radius
        g=np.minimum(r*1.77/math.sqrt(N)*.62,s.H*.035).astype('f4');g=np.maximum(g,cv2.blur(g,(5,5))*.9);g=cv2.GaussianBlur(g,(0,0),1.5)
        if g.max()<.35:return a
        g=cv2.resize(g,(s.W,s.H));L=[a];sg=[0.];q=.6
        while q<g.max()*1.5 and len(L)<9:
            k=max(1,int(q/2.2));b=cv2.resize(a,(s.W//k,s.H//k),interpolation=cv2.INTER_AREA) if k>1 else a;b=cv2.GaussianBlur(b,(0,0),math.sqrt(max(q*q-(k*.29)**2,.01))/k);L.append(cv2.resize(b,(s.W,s.H)) if k>1 else b);sg.append(q);q*=1.7
        i=np.interp(g,sg,np.arange(len(sg))).astype('f4');o=np.zeros_like(a)
        for j,b in enumerate(L):w=np.clip(1-np.abs(i-j),0,1);o+=b*w[...,None]
        return o
def skyprog(E,name,glsl):
    k='sky_'+name
    if k not in E.progs:
        p=E.ctx.program(vertex_shader=FSQ,fragment_shader=COMMON+'in vec2 v;out vec4 o;uniform mat4 uIVP;uniform vec3 uCam;uniform float uT;uniform vec4 uA,uB;uniform sampler2D uTex;'+glsl+'void main(){vec4 a=uIVP*vec4(v*2.-1.,1,1);vec3 d=normalize(a.xyz/a.w-uCam);o=vec4(sky(d,v),1);}');E.progs[k]=(p,E.ctx.vertex_array(p,[]))
    return E.progs[k]
def sky(E,name,glsl,t=0,A=(0,0,0,0),B=(0,0,0,0),tex=None):
    def f(E,VP):
        p,va=skyprog(E,name,glsl);E.ctx.disable(moderngl.DEPTH_TEST);E.setu(p,dict(uIVP=np.linalg.inv(VP),uCam=np.linalg.inv(E.V)[:3,3],uT=t,uA=A,uB=B,uEnv=3,uIrr=4,uTex=0));E.ev[0].use(3);E.ev[1].use(4);(E.texs[tex] if tex else E.white).use(0);va.render(vertices=3);E.ctx.enable(moderngl.DEPTH_TEST)
    return f
# ---------- finishing ----------
def bloom(a,amt=.12,thr=.8,spread=1.):
    h,w=a.shape[:2];b=np.maximum(a-thr,0);b=cv2.resize(b,(w//4,h//4),interpolation=cv2.INTER_AREA);o=np.zeros_like(b);k=h/1080
    for s,g in((3,.5),(9,.3),(26,.2)):o+=cv2.GaussianBlur(b,(0,0),s*k*spread)*g
    return a+cv2.resize(o,(w,h),interpolation=cv2.INTER_LINEAR)*amt*8
def tone(a,knee=.62):
    a=np.maximum(a,0);k=1-knee;return np.where(a<knee,a,knee+k*(1-np.exp(-(a-knee)/k)))
def save(path,a):  # a: sRGB float 0..1 RGB
    os.makedirs(os.path.dirname(path),exist_ok=True);cv2.imwrite(path,(np.clip(a,0,1)*255+.5).astype('u1')[:,:,::-1],[cv2.IMWRITE_PNG_COMPRESSION,1])
# ---------- geometry ----------
def grid(nx,ny,w,h,floor=False):
    x=np.linspace(-w/2,w/2,nx);y=np.linspace(-h/2,h/2,ny);X,Y=np.meshgrid(x,y);i=np.arange(nx*ny).reshape(ny,nx);q=np.stack([i[:-1,:-1],i[:-1,1:],i[1:,1:],i[:-1,:-1],i[1:,1:],i[1:,:-1]],-1).reshape(-1,3);q=(q[:,::-1] if floor else q).reshape(-1);return X,Y,q
def quad(E,w=1,h=1):
    p=np.array([[-w/2,-h/2,0],[w/2,-h/2,0],[w/2,h/2,0],[-w/2,h/2,0]]);return Mesh(E,p,np.tile([0,0,1.],(4,1)),[0,1,2,0,2,3],np.array([[0,1],[1,1],[1,0],[0,0.]]))
def tube(pts,r,sides=10,up=(0,1,0)):
    p=np.asarray(pts,'f8');n=len(p);t=np.gradient(p,axis=0);t/=np.linalg.norm(t,axis=1,keepdims=True)+1e-12;N=np.empty_like(p);v=nz(np.cross(t[0],up) if abs(np.dot(t[0],up))<.99 else np.cross(t[0],(1,0,.1)))
    for i in range(n):v=v-t[i]*np.dot(v,t[i]);v=v/(np.linalg.norm(v)+1e-12);N[i]=v
    B=np.cross(t,N);a=np.linspace(0,2*np.pi,sides+1);c,s=np.cos(a),np.sin(a);nr=N[:,None]*c[None,:,None]+B[:,None]*s[None,:,None];r=np.broadcast_to(np.asarray(r,'f8'),(n,));P=p[:,None]+nr*r[:,None,None]
    L=np.concatenate([[0],np.cumsum(np.linalg.norm(np.diff(p,axis=0),axis=1))]);uv=np.stack(np.broadcast_arrays((a/(2*np.pi))[None],L[:,None]),-1)
    return P.reshape(-1,3),nr.reshape(-1,3),uv.reshape(-1,2)
def tubeidx(n,sides=10):
    i=np.arange(n*(sides+1)).reshape(n,sides+1);return np.stack([i[:-1,:-1],i[1:,1:],i[1:,:-1],i[:-1,:-1],i[:-1,1:],i[1:,1:]],-1).reshape(-1)
class Tube(Mesh):
    def __init__(s,E,n,sides=10):s.nn,s.sd=n,sides;z=np.zeros((n*(sides+1),3));Mesh.__init__(s,E,z,z,tubeidx(n,sides),dyn=True)
    def set(s,pts,r):p,n,u=tube(pts,r,s.sd);s.update(p,n,uv=u)
def label(E):
    '''woven brand label: neck and hem'''
    if 'wlabel' in E.texs:return
    import sk;s=sk.Surf(640,320);c=s.c;c.clear(0);c.drawRect(sk.skia.Rect.MakeWH(640,320),sk.P(ORANGE));p=sk.text_path('dela','FUNKYTZ',88,0,0,track=3,align='l');b=p.computeTightBounds();p.offset(320-b.centerX(),160-b.centerY());c.drawPath(p,sk.P(CREAM));a=sk.straight(s.np()).astype('f4');y,x=np.mgrid[:320,:640];a[...,:3]*=(.90+.10*(((x//2+y//3)%3)>0))[...,None];E.tex('wlabel',a.clip(0,255).astype('u1'),wrap=False)
SIMUNI={'tee-m':dict(uTabP=(.150,-.700),uRib=0.,uSlv=(.545,.840)),'hoodie-m':dict(uTabP=(.165,-.622),uRib=1.,uSlv=(.620,.785)),'pants-m':dict(uRib=-1.,uSlv=(1.,0.))}
def garment(E,name):
    f=f'{A}/sim/{name[:-2]}.mesh.npz'
    if os.path.exists(f) and not os.environ.get('OLDCLOTH'):
        z=np.load(f);r,_=fzload(name);m=Mesh(E,z['p'],z['n'],z['idx'].reshape(-1),z['uv'],z['ext'],z['k'],[z[f'm{i}'] for i in range(4)],r['mMax']);m.info=r;m.uni=SIMUNI[name];label(E);m.tb='wlabel';cu=np.array(r['curves'],'f8');m.curve=lambda t,fps=30.:tuple(np.interp((t*fps)%cu.shape[1],np.arange(cu.shape[1]+1),np.append(c,c[0])) for c in cu);return m
    r,P=fzload(name);px=r['px'];p=P['pos'].reshape(-1,4)[:,:3]*px;nk=P['nrm'].reshape(-1,4);n=nk[:,:3]/127.
    md=[P[f'mp{i}'].reshape(-1,4)[:,:3]/127. for i in range(4)] if 'mp0' in P else None
    m=Mesh(E,p,n,P['index'],P['uv'].reshape(-1,2)*px,P['ext'].reshape(-1,4)/255.,nk[:,3],md,r.get('mMax',0));m.info=r;m.uni=SIMUNI.get(name,{});cu=r.get('curves')
    if cu:
        cu=np.array(cu,'f8');m.curve=lambda t,fps=30.:tuple(np.interp((t*fps)%cu.shape[1],np.arange(cu.shape[1]+1),np.append(c,c[0])) for c in cu)
    return m
def inst_buf(E,mats,cols=None):
    m=np.asarray(mats)[:,:3,:].reshape(-1,12);c=np.ones((len(m),4)) if cols is None else np.asarray(cols);return E.ctx.buffer(np.hstack([m,c]).astype('f4').tobytes())
