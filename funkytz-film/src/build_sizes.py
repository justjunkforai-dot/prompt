"""34-38 s, second half: a size for everybody (four real people, one letter each), then cut / sew / print / wear, then a rim light finds somebody in the dark"""
from type3d import *
import ppl
from ppl import put,person,L
MATS['sil']='''uniform vec4 uSw2;uniform float uTh2;void mat_(inout Mat m){vec4 t=texture(uTex,U);if(t.a<uTh2)discard;m.a=1.;m.base=vec3(0);m.ao=0.;m.sheen=0.;m.rough=1.;
 float e=smoothstep(.80,.06,X.r),y=.5-U.y;float s=exp(-pow((y*.9+(U.x-.5)*uSw2.y-uSw2.x)/.17,2.));vec3 n=normalize(N);float side=smoothstep(-.35,.55,n.x*uSw2.y+n.y*.8);
 float l=dot(t.rgb,vec3(.3,.59,.11));m.emit=uP0.rgb*(e*e*e*(.05+1.0*side)*(.22+1.6*s)*(.30+.9*l)+t.rgb*uSw2.z*(.25+2.6*s));}'''
MATS['pill']='void mat_(inout Mat m){vec4 t=texture(uTex,U);if(t.a<.004)discard;m.a=t.a*uAlpha;m.base=vec3(0);m.ao=0.;m.sheen=0.;m.emit=t.rgb*.92;}'
#      time letter backdrop ink person
SIZE=[(2.,'S',GOLD,BLACK,'build-s'),(2.25,'M',MAROON,PINK,'build-m'),(2.5,'L',PINK,MAROON,'build-l'),(2.75,'XL',TEAL,BLACK,'build-xl')]
def pills(E):
    """the size picker from the shop: one bar that stays put across the cuts, the chosen size lights up"""
    hx=lambda c:tuple(float(x) for x in srgb(np.array(c)))
    for k in range(4):
        s=sk.Surf(1200,260);c=s.c;c.clear(0);c.drawRoundRect(skia.Rect.MakeXYWH(6,6,1188,248),124,124,sk.P(BLACK))
        for i,w in enumerate(('S','M','L','XL')):
            x=30+i*290;on=i==k
            if on:c.drawRoundRect(skia.Rect.MakeXYWH(x,30,270,200),100,100,sk.P(ORANGE))
            p=sk.text_path('dela',w,122,0,0,align='l');b=p.computeTightBounds();p.offset(x+135-b.centerX(),130-b.centerY());c.drawPath(p,sk.P(CREAM if on else tuple(np.array(CREAM)*.38)))
        E.tex(f'pill{k}',sk.straight(s.np()),wrap=False)
class Sizes:
    def __init__(s,E):
        s.q=quad(E);s.W={w:text3d(E,'dela',w,1.,.30,.02) for w in('S','M','L','X')};pills(E)
    def hud(s,E,k,u=1.):
        e,g=E.c['eye'],E.c['tgt'];f=nz(g-e);r=nz(np.cross(f,(0,1,0)));up=np.cross(r,f);R=rot(f,E.c['roll'])[:3,:3];r,up=R@r,R@up;d=E.c['focus']-(.32 if k==2 else .13);h=2*d*math.tan(math.radians(E.c['fov']/2));B=np.eye(4);B[:3,0]=r;B[:3,1]=up;B[:3,2]=-f;P=e+f*d-up*h*.425;w=h*.42;E.draw(s.q,'pill',tr(*P)@B@sc(w,w*260/1200,1),tex=f'pill{k}',blend=True,cast=False,uSpec=0.)
    def lights(s,E,sd=1):
        E.env('studio');E.u.update(uKeyPos=(-1.7*sd,1.6,2.4),uKeyCol=(2.,1.95,1.88),uAmb=.70,uSky=.6,uRim=(0,0,0));E.keyc=(0,0,-.3);E.keyr=1.5;E.keysize=.16;E.skyr=1.5
    def let(s,E,w,x,y,z,W,H,ink,bg,M=np.eye(4),dp=.42):
        m=s.W[w];E.draw(m,'paint',tr(x,y,z)@M@sc(W/m.w,H,dp),uBase=tuple(np.array(ink)*.74+.012),uP0=tuple(np.array(ink)*.32+np.array(bg)*.10)+(0,),uRough=.6,uSpec=.3)
    def __call__(s,E,t):  # t 2..3
        k=min(3,int((t-2)/.25+1e-4));T0,wd,bg,ink,f=SIZE[k];q=t-T0;kick=math.exp(-q*22);fl=math.exp(-q*18);sd=1 if k%2==0 else -1;s.lights(E,sd);D=1.494
        u=eo((q+.022)/.082,3);sq=.16*math.exp(-q*20)*math.cos(q*55);v=eo((q+.010)/.095,3);sh=.010*math.exp(-q*24)*(1+k*.5)
        z=D+(.03,.0,.0,.02)[k]-.30*q-.06*kick;yaw=sd*(.09-.45*q);e=np.array([math.sin(yaw)*z+sh*math.sin(t*190),(.0,-.05,-.04,-.10)[k]+sh*math.cos(t*170),math.cos(yaw)*z]);E.cam(e,(0,0,0),fov=37,focus=z-.03,ap=.008 if k!=2 else .003,near=.04,far=30,roll=sd*(.045*kick+.02-.10*q))
        E.draw(s.q,'plain',tr(0,0,-.95)@sc(12,7,1),uBase=tuple(np.array(L(bg))*(1+.45*fl)),uSpec=0.,uSky=.12,cast=False,uRough=1.)
        drop=lambda ang:tr(0,0,(1-u)*(1.1 if k!=2 else .22))@rz((1-u)*ang)@sc(1+(1-u)*.5+sq*.35,1-sq+(1-u)*.5,1)
        up=lambda y0:(1-v)*-.42+y0
        pop=1+.05*math.exp(-q*16)
        if k==0:    # small: she stands in front of an S twice her size
            s.let(E,'S',.15,.05,-.34,.88,.94,ink,bg,drop(.35));put(E,f,tr(-.30,up(-.015),.02)@ry(sd*(1-v)*.9)@sc(.90*pop),wrap=bg,sw=-.7+3.5*q,fl=.35*fl,wr=.26,gain=1.22)
        elif k==1:  # medium: closer, the M leans in from the other side
            s.let(E,'M',-.31,.075,-.34,1.12,.88,ink,bg,drop(-.35));put(E,f,tr(.40,up(-.10),.02)@ry(sd*(1-v)*.9)@sc(1.10*pop),wrap=bg,sw=-.7+3.5*q,fl=.5*fl,wr=.30,gain=1.02)
        elif k==2:  # large: he stands inside the L, its foot runs in front of him
            s.let(E,'L',-.01,-.010,.11,1.20,.81,ink,bg,drop(.25),dp=.24);put(E,f,tr(.20,up(.14),-.12)@ry(sd*(1-v)*.9)@sc(1.40*pop),wrap=bg,sw=-.7+3.5*q,fl=.4*fl,wr=.28)
        else:       # extra large: too big for one side
            o=(1-u);s.let(E,'X',-.565-o*.7,.03,-.30,.76,.92,ink,bg,sc(1+sq*.3,1-sq,1)@rz(o*.4));s.let(E,'L',.63+o*.7,.03,-.30,.64,.92,ink,bg,sc(1+sq*.3,1-sq,1)@rz(-o*.4));put(E,f,tr(.0,up(-.040),.03)@sc(1.10*pop),wrap=bg,sw=-.7+3.5*q,fl=.5*fl,wr=.28)
        s.hud(E,k);return tuple(np.array(bg)*.9)
    def dark(s,E,t):  # t 0...5 lights off: a rim light runs over the shoulders
        E.env('dark');E.u.update(uAmb=.02,uKeyCol=(0,0,0),uRim=(0,0,0));D=1.47-.17*eio(t/.5,1.4);a=-.10+.16*t;e=np.array([math.sin(a)*D,-.02,math.cos(a)*D]);E.cam(e,(0,.03,0),fov=37,focus=D-.04,ap=.010,near=.04,far=20,roll=.02-.05*t)
        f='dragon-touch-tee_0';put_=person(E,f);x=eio(pr(.02,.5,t),1.3);E.draw(put_,'sil',tr(.02,-.135,0)@sc(1.16),tex='pp_'+f,cut=.5,cast=False,uTh2=.03+.94*((E.si*.6180339887+.31)%1.),uSw2=(mix(.62,-.42,x),1.,.030*ss(.05,.35,t),0),uP0=(2.6,2.55,2.6,0),uSpec=0.);return (.002,.002,.0025)
