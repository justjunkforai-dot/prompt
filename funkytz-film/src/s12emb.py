"""second half of the custom-design scene (s12 local 4..8): a rose is thread-painted, the caption is stitched, then the same flower stays where it is on
the screen while hoodie, tee and shirt change round it (each has its own layout and place), last all four at once. used by s12.Shot.emb / .many"""
from eng import *;import needle,rosev2,satcap
from stitch import Thread
from letters import varsity
from scipy.ndimage import gaussian_filter1d as gf
RED2=tuple(np.array(MAROON)*1.);DTEAL=tuple(np.array(TEAL)*.40)
BG2=[(6.,TEAL,'HOODIES',MAROON),(6.5,PINK,'TEES',DTEAL),(7.,GOLD,'SHIRTS',MAROON),(7.5,ORANGE,'ANYTHING',BLACK)]
#          height in the scene, heart of the flower in the photo (share of w,h)
ROSE=dict(hood=(1.38,.4591,.5981),tee=(1.665,.5817,.4857),shirt=(1.50,.5990,.4861),jacket=(1.45,.6267,.4115))
RX,RY,R0=-.345,-.372,1.90   # where the heart of the flower stands in all three looks; lens distance at the cut
U_H=.0905*1.38*R0/(R0-.05)/(2*R0*math.tan(math.radians(19.5)));SX=RX*R0/(R0-.05)/(2*R0*math.tan(math.radians(19.5)));SY=(RY+.24)*R0/(R0-.05)/(2*R0*math.tan(math.radians(19.5)))  # its size and place in frame heights: the pull-back of `emb` ends there
MATS['clothp']=MATS['weave'].replace('*X.r','').replace('mix(1.,w.z,.85)','mix(1.,w.z,.75)').rstrip()[:-1]+'float g=clamp(((X.r<1.5?uP1.y:uP1.z)-X.r)*40.,0.,1.);m.base*=mix(vec3(1.),vec3(.66,.58,.50),g*smoothstep(-.002,-.028,X.g));}'
PUCK='void deform(inout vec3 q,inout vec3 m){float g=clamp(((e.x<1.5?uBend.y:uBend.z)-e.x)*40.,0.,1.)*uBend.x;q.z+=e.y*g;m=normalize(vec3(-e.zw*g,1.));}'
MATS['patchv']='''void mat_(inout Mat m){vec4 t=texture(uTex,U);if(t.a<.5)discard;if(uP0.x<.5)m.base=uBase*(.6+.4*vn(U*vec2(600.,120.)));else{float l=dot(t.rgb,vec3(.3,.6,.1));m.base=t.rgb*.86;m.n=normalize(m.n+vec3(-vec2(dFdx(l),dFdy(l))*.8,0.));}m.sheen=.06;m.rough=.9;m.ao=1.;}'''
MATS['patchsh']='void mat_(inout Mat m){vec2 w=smoothstep(vec2(0.),vec2(.03,.16),min(U,1.-U));m.a=smoothstep(.0,.9,textureLod(uTex,U,uP0.x).a)*w.x*w.y*uAlpha;m.base=vec3(0);m.ao=0.;m.sheen=0.;m.emit=vec3(0.);}'
# moving shine on the silk: threads flash when they lie across the light. uTex: cos2a, sin2a, cover; uTexB: the photo; uP0: light x,y, tightness, strength
MATS['shine']='''uniform vec2 uCx;void mat_(inout Mat m){if(P.x<uCx.x||P.x>uCx.y)discard;vec4 t=texture(uTex,U);float k=t.b;if(k<.05)discard;vec2 d=t.rg/k*2.-1.;float a=.5*atan(d.y,d.x);vec3 T=vec3(cos(a),sin(a),0.);vec2 h=(P.xy-uP0.xy)*uP0.z;vec3 H=normalize(vec3(h,1.));float th=dot(T,H);float s=pow(max(0.,1.-th*th),26.)*exp(-dot(h,h)*.55);vec3 c=texture(uTexB,X.rg).rgb;
m.a=1.;m.base=vec3(0);m.ao=0.;m.sheen=0.;m.rough=1.;m.emit=(c*1.15+.045)*s*uP0.w*k*length(d);}'''
_sh={}
def shine(E,n):
    """small mesh over the embroidery of one photo, on the relief of the person"""
    if (id(E),n) not in _sh:
        import ppl
        m=ppl.person(E,'rv-'+n);Z,asp=m.zf;H,W=Z.shape;x0,y0,x1,y1=np.load(T+f'/rv-{n}_tb.npy');X_,Y_,I=grid(36,36,1.,1.);u=X_+.5;v=.5-Y_;pu=x0+(x1-x0)*u;pv=y0+(y1-y0)*v;z=cv2.remap(Z.astype('f4'),(pu*(W-1)).astype('f4'),(pv*(H-1)).astype('f4'),cv2.INTER_LINEAR)
        t=cv2.imread(T+f'/rv-{n}_t.png');E.tex('sh_'+n,np.dstack([t[...,::-1],np.full(t.shape[:2],255,'u1')]),srgb8=False,wrap=False);_sh[id(E),n]=Mesh(E,np.stack([(pu-.5)*asp,.5-pv,z+.003],-1).reshape(-1,3),np.tile([0,0,1.],(u.size,1)),I,np.stack([u,v],-1).reshape(-1,2),ext=np.stack([pu,pv,0*pu,0*pu],-1).reshape(-1,4))
    return _sh[id(E),n]
def cloth(E,R,cap):
    """canvas that is drawn in round the stitches as they are sewn. ext: moment of sewing (rose 0..1, caption 2..3), height, slopes"""
    k=110.;x0,x1,y0,y1=-3.1,3.1,-3.55,2.05;W,H=int((x1-x0)*k),int((y1-y0)*k);M=np.zeros((H,W),'u1');O=np.zeros((H,W),'f4');q_=lambda x,y:(int((x-x0)*k*16),int((y1-y)*k*16))
    for st,a in((R.st,0.),(cap,2.)):
        for i,q in enumerate(st):v=a+i/len(st);cv2.line(M,q_(*q[:2]),q_(*q[2:]),1,3,cv2.LINE_8,4);cv2.line(O,q_(*q[:2]),q_(*q[2:]),v,3,cv2.LINE_8,4)
    d,l=cv2.distanceTransformWithLabels(1-M,cv2.DIST_L2,5,labelType=cv2.DIST_LABEL_PIXEL);ys,xs=np.where(M>0);d=d/k;rg=np.random.default_rng(2);n=cv2.GaussianBlur(rg.normal(0,1,(H,W)).astype('f4'),(0,0),4.5);n/=n.std();L=np.zeros(l.max()+1,'f4');L[l[ys,xs]]=n[ys,xs];r=cv2.GaussianBlur(L[l],(0,0),1.6);L[l[ys,xs]]=O[ys,xs];o=np.where(M>0,O,L[l]);small=np.where(o>1.5,.45,1.)
    z=small*(-.030*np.exp(-d/.060)+.0055*r*np.exp(-((d-.10)/.10)**2)*(M<1));z=cv2.GaussianBlur(z.astype('f4'),(0,0),2.2);ed=np.minimum.reduce([*np.meshgrid(np.minimum(np.arange(W),np.arange(W)[::-1]),np.minimum(np.arange(H),np.arange(H)[::-1]))])/k;z*=np.clip(ed/.15,0,1)
    gy,gx=np.gradient(z);gx*=k;gy*=-k;nx,ny=250,225;xs=np.concatenate([[-80.],np.linspace(x0+.01,x1-.01,nx),[80.]]);yy=np.concatenate([[-60.],np.linspace(y0+.01,y1-.01,ny),[60.]]);X,Y=np.meshgrid(xs,yy);px=((X-x0)*k).astype('f4');py=((y1-Y)*k).astype('f4');s=lambda a:cv2.remap(a.astype('f4'),px,py,cv2.INTER_LINEAR,borderMode=cv2.BORDER_CONSTANT)
    so=cv2.remap(o.astype('f4'),px,py,cv2.INTER_NEAREST,borderMode=cv2.BORDER_CONSTANT);h,w=X.shape;i=np.arange(h*w).reshape(h,w);ix=np.stack([i[:-1,:-1],i[:-1,1:],i[1:,1:],i[:-1,:-1],i[1:,1:],i[1:,:-1]],-1).reshape(-1)
    return Mesh(E,np.stack([X,Y,0*X],-1).reshape(-1,3),np.tile([0,0,1.],(X.size,1)),ix,np.stack([X,Y],-1).reshape(-1,2),ext=np.stack([so,s(z),s(gx),s(gy)],-1).reshape(-1,4))
def init(s,E):
    s.CH={w:varsity(E,w,CREAM,f) for _,_,w,f in BG2};s.R=rosev2.Rose2(E);c=(s.R.st[:,:2]+s.R.st[:,2:])/2
    s.cap,_,_=satcap.line('YOUR EMBROIDERY',5.3,.0122);s.cap[:,[1,3]]-=2.84;s.ct=Thread(E,len(s.cap)+4,5,5);s.nd=needle.build(E);s.th=Tube(E,160,10);s.fl=cloth(E,s.R,s.cap);s.lens=lens(E);F_=s.R.r['first'];ks=s.R.r['kinds'];lf=[i for i,k in enumerate(ks) if k=='leaf'];s.h0=F_[lf[4]]+90;s.h1=F_[ks.index('petal')]
    a=np.random.default_rng(8);n=26;s.bu=[(2*math.pi*(i+.5*a.uniform(-.6,.6))/n,a.uniform(.75,1.15),a.uniform(.028,.055)) for i in range(n)];s.bt=Thread(E,n+2,4,4)
def lens(E):
    """camera of `emb` before the pull-back: close over a leaf, then one long climb back until rose and words are in the frame"""
    from scipy.interpolate import PchipInterpolator as Pc,CubicSpline as Cs
    k=np.array([-.10,0.,.35,.60,.78,.96,1.32,2.1]);tg=np.array([(.40,-.95,0),(.32,-.84,0),(.10,-.30,.03),(.02,.18,.03),(.0,.0,.02),(0,-.84,0),(0,-.86,0),(0,-.86,0)]);dr=np.array([(-.44,-.62,.62),(-.40,-.62,.66),(-.16,-.66,.72),(.08,-.56,.82),(.12,-.46,.88),(.10,-.33,.94),(.06,-.30,.955),(-.05,-.29,.955)]);ds=np.array([1.28,1.36,1.85,2.65,4.2,7.05,7.25,7.0]);ro=np.array([-.22,-.19,-.05,.05,.07,.07,.06,.03]);f=[Pc(k,tg),Pc(k,dr),Pc(k,np.log(ds)),Pc(k,ro)];return lambda x:(f[0](x),nz(f[1](x)),math.exp(float(f[2](x))),float(f[3](x)))
def n(t):
    """passes at local time t (4..8 of s12)"""
    return 36 if t<5.72 else 24 if t<5.80 else 48 if t<6. else 40 if min(abs(t-c) if t>=c else 9 for c in(6.,6.5,7.))<.13 else 44 if 7.5<=t<7.86 else 24
def emb(s,E,t):  # 0..2
    rosev2.mats();E.defaults();E.weave('canvas');n=len(s.R.st);nc=len(s.cap);i1,i2=s.h0,s.h1;hd=lambda x:float(np.interp(x,[0,.20,1.0,1.5],[i1,i2,i2+(n-i2)*.60,n]));f=hd(E.ft-4.);h=hd(t);hc=pr(.95,1.62,E.ft-4.)*1.02
    if E.si==0:s.ct.set(s.cap,np.tile(np.array((.020,.0125,.0125)),(nc,1)),.0162,np.clip((hc*nc-np.arange(nc))/3.,0,1),np.full(nc,.010))
    at=lambda C,z=.05:np.array([np.interp(h,np.arange(len(C)),C[:,0]),np.interp(h,np.arange(len(C)),C[:,1]),z]);ft=E.ft-4.;tc=ft+(t-ft)*.5   # the lens itself has half the shutter: stitches stay readable
    v=eio(pr(.55,1.35,t),2.2);kk=math.exp(-(t-1.5)*9) if t>1.5 else 0;g,dr,H,roll=s.lens(tc);H-=.15*kk;c=g+dr*H;fov=mix(36,40,v);foc=g
    # pull-back that ends with the flower exactly where, and as big as, it stands on the hoodie one frame later
    out=eio(pr(1.80,1.992,tc),2.5);D=1/(U_H*2*math.tan(math.radians(20)));C1=np.array([-SX/U_H,.46-SY/U_H,D+.12]);c=mix(c,C1,out);g=mix(g,C1*np.array([1,1,0]),out);roll*=1-out;d=np.linalg.norm(c-g)
    E.cam(c,g,up=(0,1,0),fov=fov,focus=d-.03,ap=.016*(1-.65*v)*(1-out),near=.05,far=90,roll=roll)
    L=t*2.2;vv=v*(1-.0*out);kr=mix(1.6,4.2,v)+3.*out;E.u.update(uFog=mix(.5,.04,v)*(1-out),uFog0=H+1.0,uFogCol=tuple(np.array(CREAM)*.6),uKeyPos=(foc[0]*(1-v)-4.5*math.cos(L*.6),3.5+1.5*math.sin(L),4.0),uKeyCol=(2.3,2.2,2.05),uAmb=.42,uSky=.6);E.keyc=tuple(foc*(1-v)+np.array([0,-.4,0])*v);E.keyr=kr;E.keysize=.5;E.skyr=E.keyr
    pg=(1.,f/n if f<n else 1.1,2.+hc);E.draw(s.fl,'clothp',deform=PUCK,cast=False,uBase=(.545,.495,.40),uRough=.95,uSheen=.10,uSpec=0.,uWeaveS=2.2,uWeaveN=.8,uBend=pg+(0.,),uP1=pg+(0.,));s.R.draw(E,f,.9)
    if s.ct.n and t>.94:E.draw(s.ct.mesh,'silk',inst=s.ct.buf,ninst=s.ct.n,uSpec=.3,uP0=(1.3,0,0,0))
    if t<1.7:
        ph=(ft+(t-ft)*.6)*15;pc=at(s.R.c0);tip=np.array([pc[0]+.10*math.cos(ph*math.pi),pc[1]+.05*math.cos(ph*math.pi),.10+.34*abs(math.sin(math.pi*ph))**.8+5*ei(pr(1.48,1.7,t),2)]);ey=tip+np.array([.12,.55,2.2])*1.05;E.draw(s.nd,'steel',needle.place(tip,ey)@sc(1,2.1,2.1),uBase=(.85,.85,.87),uRough=.18,uMetal=1.,ENV='dark',uAmb=1.6)
        eh=tip+(ey-tip)*.92;last=np.array([pc[0],pc[1],.10]);q=np.linspace(0,1,160)[:,None];pts=last*(1-q)**3+3*(last+np.array([-.05,-.05,.35]))*q*(1-q)**2+3*(eh+np.array([-.45,-.3,.55]))*q*q*(1-q)+eh*q**3;s.th.set(pts,.0115);E.draw(s.th,'thread',uBase=tuple(s.R.co[min(n-1,int(h))]),uRough=.7,uSheen=.3,uP0=(3,30.,900,0))
    return tuple(np.array(CREAM)*.6)
def many(s,E,t):  # 6..8 (s12x goes on to 9.5)
    import ppl
    E.defaults();E.weave('knit');k=max(0,sum(t>=b[0]-1e-4 for b in BG2)-1);tb,bg,wd,fe=BG2[k];q=t-tb;kick=math.exp(-q*10);fl=math.exp(-q*15);wide=k==3
    E.u.update(uKeyPos=(-2.6,2.3,2.3),uKeyCol=(2.05,2.,1.9),uAmb=.62,uSky=.72,uRim=(0,0,0));E.keyc=(0,-.4,-.2);E.keyr=1.7;E.keysize=.3;E.skyr=E.keyr
    def who(n,x,y,M=np.eye(4),clip=(-99.,99.),sc_=1.,sl=None,**u):  # person n, heart of the flower at (x,y); sl: light for the silk
        h,cx,cy=ROSE[n];f='rv-'+n;m=ppl.person(E,f);h=h*sc_;M=tr(x,y,0)@M@tr(-(cx-.5)*m.w*h,-(.5-cy)*h,0)@sc(h);ppl.put(E,f,M,clip=clip,**u)
        if sl:E.draw(shine(E,n),'shine',M,tex='sh_'+n,texb='pp_'+f,blend=True,add=True,cast=False,uCx=clip,uSpec=0.,uP0=sl)
    fc=np.array(fe);n,asp=s.CH[wd]
    def patch(M,W0,sq,z0=0.,sh=.0):
        if sh:E.draw(s.card,'patchsh',M@tr(.010,-.016,-.004)@sc(W0*1.02,W0/asp*1.10,1),tex=n,blend=True,cast=False,uP0=(5.,0,0,0),uAlpha=sh,uSpec=0.)
        for i in range(6):E.draw(s.card,'patchv',M@tr(0,0,.0045*i)@sc(W0*(1+sq*.4),W0/asp*(1-sq),1),tex=n,cut=.5,uBase=tuple(fc*.55),uP0=(1. if i==5 else 0.,0,0,0),uSpec=0.,cast=i in(0,5))
    if not wide:
        sd=1 if k%2 else -1;R=R0-.03*(1-kick)-.05*q;a=-sd*.17*q;e=np.array([math.sin(a)*R,-.24,math.cos(a)*R]);E.cam(e,(0,-.24,0),fov=39,focus=R-.05,ap=0.,near=.05,far=40,roll=.018*sd*(kick-math.exp(-q*40)))
        E.draw(s.card,'plain',tr(0,0,-.75)@sc(14,8,1),uBase=tuple(np.array(bg)*(.66+.3*fl)),uRough=1.,uSpec=0.,uSky=0.,cast=False)
        pop=1+.035*math.exp(-q*11)*math.sin(min(1.,q*9)*math.pi);who(('hood','tee','shirt')[k],RX,RY,sc(pop),wrap=bg,sw=-.7+2.4*q,fl=.40*fl,wr=.26,sl=(RX-.5+2.2*q,RY+.25-.6*q,2.6,.55))
        # the word is a patch on the wall beside the head
        zw=-.70;f_=(R-zw)/R;W0=1.03;u=eo((q+.03)/.12,3);sq=.13*math.exp(-q*13)*math.cos(q*42);hw=R*math.tan(math.radians(19.5))*16/9;cx=hw*.915-W0/2-.012*q;P=np.array([math.cos(a)*cx,-.24+.285,-math.sin(a)*cx]);P=e+(P-e)*(f_*u+.55*(1-u))   # stays put in the frame, whatever the lens does
        patch(tr(*P)@ry(a)@rz(.030*sd+(1-u)*.35)@rx(-.5*(1-u)),W0*(f_*u+.75*(1-u)),sq)
        # burst of loose thread ends round the flower on the cut
        if q<.17 and E.si==0:
            hz=dict(hood=.0905,tee=.0530,shirt=.0545)[('hood','tee','shirt')[k]]*ROSE[('hood','tee','shirt')[k]][0]*1.12;g=(E.ft-tb)/.17;g=cl(g);r0=hz*(1.02+.55*eo(g,2));o=[];
            for an,l,w in s.bu:c_,s_=math.cos(an),math.sin(an);a0=r0*l+hz*.25*g;L_=hz*.42*l*math.sin(math.pi*min(1.,g*.82+.12));o.append((RX+c_*a0,RY+s_*a0,RX+c_*(a0+L_),RY+s_*(a0+L_)))
            s.bt.set(np.array(o),np.tile(np.array(CREAM if k!=1 else RED)*(.9),(len(o),1)),.0085*(1-.6*g),np.ones(len(o)),np.full(len(o),.09))
        if q<.17:E.draw(s.bt.mesh,'silk',inst=s.bt.buf,ninst=s.bt.n,uSpec=.3,uP0=(.8,0,0,0),cast=False)
    else:
        R=2.02-.10*eo(q/.5,2)-.03*max(0,q-.5);Vh=2*R*math.tan(math.radians(19.5));W_=Vh*16/9*1.02;p=W_/4;yc=-.24;e=np.array([.015*math.sin(q*2.),yc,R]);E.cam(e,(e[0],yc,0),fov=39,focus=R-.05,ap=0.,near=.05,far=40)
        E.draw(s.card,'plain',tr(0,yc,-.30)@sc(12,7,1),uBase=tuple(np.array(GOLD)*.66*(1-ss(.12,.36,q))+.010),uRough=1.,uSpec=0.,uSky=0.,cast=False);Hp=Vh*1.16
        for i,(nm,c,ox,y,hs) in enumerate((('hood',TEAL,.004,-.335,1.055),('tee',PINK,.125,-.250,.885),('shirt',GOLD,.095,-.215,.940),('jacket',ORANGE,.095,-.185,1.0))):
            v=pr(i*.040-.035,.20+i*.040,q);b=1-(1-v)**3*math.cos(v*3.5) if v<1 else 1.;dy=(1-b)*Hp*1.05*(1 if i%2 else -1);x=(i-1.5)*p;f=math.exp(-max(0,q-.12-i*.045)*12);g=.006
            E.draw(s.card,'plain',tr(x,yc+dy,-.012)@sc(p-g,Hp,1),uBase=tuple(np.array(c)*(.66+.3*f)),uRough=1.,uSpec=0.,uSky=0.,cast=False)
            who(nm,x+ox,y+dy+.006*math.sin(t*3.2+i*1.5),clip=(x-(p-g)/2,x+(p-g)/2),sc_=hs*(1+.008*math.sin(t*1.7+i*1.3)),wrap=c,sw=-.7+1.2*q+i*.2,fl=.4*f,wr=.24,cast=False,sl=(-1.6+3.4*q,-.1-.3*q,1.9,.55))
        qq=q-.20;u=eo((qq+.03)/.12,3) if qq>-.03 else 0.;sq=.13*math.exp(-max(0,qq)*13)*math.cos(qq*42)
        fz_=(R-.15)/R;yb=-.24-(R*math.tan(math.radians(19.5))*.915-1.50/asp/2-.016)   # lower edge 4 % above the frame edge
        if u>0:patch(tr(0,-.24+(yb+.24)*fz_-(1-u)*.6,.15+(1-u)*.3)@rz(.018+(1-u)*.3)@rx(-.5*(1-u)),1.50*fz_,sq,sh=.50*u)
    return tuple(np.array(bg)*.9)
