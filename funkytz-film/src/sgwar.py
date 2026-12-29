"""Saragarhi, 2 s: one crane move out of the real print. HONOUR close on the man with the rifle, NEVER on the line of faces, RETREATS with fort, open sky and the flag flying free.
No fire, sparks or light rays anywhere in it; the words stand in the dark smoke below the faces."""
from type3d import *
from stitch import *
AK=1/532.;AX=lambda x:(x-532)*AK;AY=lambda y:-(y-680)*AK
WAVE2='void deform(inout vec3 q,inout vec3 m){float k=clamp(q.x+.5,0.,1.),a=k*(1.35-.35*k),p=k*6.2-uTime*4.1;q.y+=(sin(p)-.25)*uBend.y*a;q.z+=sin(p+1.1)*uBend.z*a;q.x-=.018*a*(1.+sin(p*.5));}'
MATS['sgi']='void mat_(inout Mat m){vec4 t=texture(uTex,U,uP1.w);float l=dot(t.rgb,vec3(.3,.6,.1)),d=U.x+U.y*.25-uP1.z;m.a=t.a*uAlpha;m.base=vec3(0);m.ao=0.;m.sheen=0.;m.emit=t.rgb*(uP1.x+uP1.y*exp(-d*d*42.)*smoothstep(.03,.45,l));}'
MATS['sgf']='void mat_(inout Mat m){vec4 t=texture(uTex,U);float k=U.x,p=k*6.2-uTime*4.1+(U.y-.5)*.9;float s=cos(p+1.1),f=mix(1.,.74+.36*s+.10*sin(p*2.3+U.y*3.),smoothstep(0.,.22,k));m.a=t.a;m.base=vec3(0);m.ao=0.;m.sheen=0.;m.emit=t.rgb*uP1.x*f;}'
MATS['sggold']=MATS['chrome'].rstrip()[:-1]+'if(K<.5){float g=clamp(O.y+.5,0.,1.),d=O.x*uP1.x+O.y*.18-uP1.z;m.emit+=uBase*(mix(.16,.44,g*g)*(.86+.28*s)+uP1.y*exp(-d*d*70.));}}'
MATS['sgs']='''void mat_(inout Mat m){vec2 q=U*uP0.xy;float a=fbm(q+vec2(-uTime*.16,uTime*.10)+uP0.z),d=fbm(q*1.7+a*1.6+vec2(-uTime*.10,uTime*.22));float h=U.y;float v=smoothstep(uP1.x,uP1.y,h+(d-.5)*uP1.z+(a-.5)*.35);v*=smoothstep(0.,.10,U.x)*smoothstep(1.,.90,U.x)*smoothstep(0.,.30,h);m.a=v*uAlpha;m.base=vec3(0);m.ao=0.;m.sheen=0.;m.emit=mix(uBase,uEmit,smoothstep(.35,.75,d)*(1.-h*.6));}'''
WORDS=(('HONOUR',.60,.180,-.352),('NEVER',.56,.180,-.352),('RETREATS',.72,.138,-.377))   # width, height, centre: shares of the frame
class War:
    def __init__(s,E):
        for n in('sky','hills','fort','row','front','flag','pole'):E.tex('sg_'+n,cv2.cvtColor(cv2.imread(f'{T}/sg_{n}.png',-1),cv2.COLOR_BGRA2RGBA),wrap=False)
        X,Y,q=grid(80,24,1,1);s.wq=Mesh(E,np.stack([X,Y,0*X],-1).reshape(-1,3),np.tile([0,0,1.],(X.size,1)),q,np.stack([X+.5,.5-Y],-1).reshape(-1,2));s.q=quad(E);s.words=[text3d(E,'anton',w[0],1.,.16,.022,track=.045) for w in WORDS]
    def view(s,t):
        """centre and height of the picture in print pixels"""
        P=[(0.,(418,800,630)),(.42,(424,804,610)),(.62,(690,796,716)),(.92,(702,792,692)),(1.16,(556,640,1044)),(2.,(540,630,1000))];e=lambda u:u
        for (a,p),(b,q) in zip(P,P[1:]):
            if t<b:u=(t-a)/(b-a);return mix(np.array(p,'f8'),np.array(q,'f8'),eio(u,2.6) if b-a<.3 else u)
        return np.array(P[-1][1],'f8')
    def __call__(s,E,t):
        E.defaults();E.env('hot');kk=sum(math.exp(-(t-b)*8) for b in(0,.5,1.) if t>=b);cx,cy,h=s.view(t);h=h*(1-.022*kk);D=h*AK/(2*math.tan(math.radians(23)))
        g=np.array([AX(cx),AY(cy),0.]);sw=mix(-.085,.085,eio(pr(0,2.,t),1.25));e=g+np.array([sw*D,-.03*D*math.cos(t*1.4),D]);q=min(t%.5,.5) if t<1.5 else 9.;sh_=.006*math.exp(-q*11)*D;e=e+np.array([math.sin(t*93),math.cos(t*81),0])*sh_
        near=pr(.50,.62,t)   # first the man with the rifle alone is sharp, then all of them
        E.cam(e,g,fov=46,focus=D,ap=0.,near=.05,far=30,roll=.012*math.sin(t*1.7));bd=mix(-.3,1.6,pr(0,.42,t%.5)) if t<1.5 else mix(-.3,1.6,pr(1.5,1.95,t));b_=.40 if t<1.5 else .28
        def L(n,x0,y0,w,h_,z_,gain=1.,s_=1.,mesh=None,mat='sgi',df='',**u):   # a sheet of the print, x0,y0,w,h in print pixels, put at depth z_ so that from the middle of the camera's sway all sheets line up as in the print
            sc_=(D-z_)/D*s_;E.draw(mesh or s.q,mat,tr(g[0]+(AX(x0+w/2)-g[0])*sc_,g[1]+(AY(y0+h_/2)-g[1])*sc_,z_)@sc(w*AK*sc_,h_*AK*sc_,1),deform=df,tex='sg_'+n if n else None,blend=True,cast=False,uSpec=0.,**{**dict(uP1=(gain,0,0,0)),**u})
        smoke=lambda x0,y0,w,h_,z_,c0,c1,al,fr,rng_,ph:L(None,x0,y0,w,h_,z_,mat='sgs',uBase=c0,uEmit=c1,uAlpha=al,uP0=(*fr,ph,0),uP1=(*rng_,0),uTime=t)
        L('sky',-560,-90,2184,860,-1.5,1.04+.05*kk,1.06)
        L('hills',-560,545,2184,330,-1.35,.95,1.06)
        fx,fy,fs=604,160,1.;L('pole',fx-15*fs+6,fy-4,30*fs,480*fs,-.95,1.05);L('flag',fx+6-3*fs,fy+20*fs,400*fs,200*fs,-.94,1.10,mesh=s.wq,mat='sgf',df=WAVE2,uBend=(0,.055,.16,0),uTime=t)
        L('fort',0,0,1064,1182,-.72,.92,uP1=(.92,0,0,mix(1.8,0,near)))
        smoke(-560,600,2184,900,-.50,(.026,.014,.009),(.17,.092,.042),.90,(5.,2.4),(.127,.46,.29),3.)
        fx,fy,fs=842,628,.72;L('pole',fx-15*fs*.9+5,fy,30*fs*.9,480*fs,-.31,.9);L('flag',fx+5-3*fs,fy+22*fs,400*fs,200*fs,-.30,1.0,mesh=s.wq,mat='sgf',df=WAVE2,uBend=(0,.05,.10,0),uTime=t+.7)
        L('row',0,0,1064,1182,-.16,1.02,uP1=(mix(.78,1.05,near),b_*.6,bd,mix(1.2,0,near)));smoke(-560,800,2184,800,-.02,(.009,.005,.004),(.045,.024,.012),.90,(6.,2.6),(.21,.56,.31),7.)
        L('front',0,0,1064,1182,.16,1.08,uP1=(1.08,b_,bd,0));smoke(-700,850,2464,620,.30,(.0045,.0028,.0025),(.022,.012,.007),.97,(5.,1.8),(.16,.52,.30),1.)
        # the word: fixed in the lower part of the picture, in front of everybody, below every face
        i=min(2,int(t/.5+1e-6));b=i*.5;u=eo((t-b+.05)/.15,3);w_,wd,hh,yc=WORDS[i];m=s.words[i];f=nz(g-e);r=nz(np.cross(f,(0,1,0)));up=np.cross(r,f);dw=.62*D;Hd=2*dw*math.tan(math.radians(23));k_=mix(1.7,1.,u)*(1+.018*(t-b));B=np.eye(4);B[:3,0]=r;B[:3,1]=up;B[:3,2]=-f;pc=e+f*dw+up*(yc*Hd);sx=wd*Hd*16/9/m.w*k_;sq=math.exp(-max(0,t-b)*13)
        c0=getattr(m,'cy',None)
        E.u.update(uKeyPos=tuple(e+up*D*1.2-r*D*.8),uKeyCol=(3.0,2.5,1.9),uAmb=1.05);E.draw(m,'sggold',tr(*pc)@B@ry((.10-.13*(t-b))*(1 if i%2 else -1))@sc(sx*(1+.03*sq),hh*Hd*k_*(1-.05*sq),sx),uBase=(1.,.66,.26),uMetal=1.,uRough=.26,uP0=(.06,0,0,0),uEmit=(.02,.010,.002),uP1=(1/m.w,.55,bd-.5,0),cast=False)
        return (.006,.0035,.0025)
