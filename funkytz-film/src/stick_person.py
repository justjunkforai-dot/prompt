"""YOUR STICKERS / STICK IT / EVERYWHERE (custom scene, 0-4 s): stickers get slapped onto a real man's plain hoodie until only the cloth is covered.
His photo is untouched above the collar; stickers are printed into the photo's own light and folds, clipped to the pieces of cloth, and fly in as curling vinyl."""
from tee import *
from custom_art import STK,sticker
import sk,skia,ppl
from stick_prep import HERO,HB,SL,SR,PT
F='stick-hood';C_=ppl.CUT;AS=1722/1605.;HT=535.;FOV=37.;TN=math.tan(math.radians(FOV/2))
CUTS=[1.,2.,2.5,3.,3.25,4.]
BG=[(0.,ORANGE,'YOUR',BLACK),(1.,TEAL,'STICKERS',ORANGE),(2.,MAROON,'STICK',GOLD),(2.5,PINK,'IT',MAROON),(3.,ORANGE,'EVERY',TEAL),(3.25,TEAL,'WHERE',RED)]
WV=[2.+.125*i for i in range(12)];EXPO=.68
PX=lambda x:(x-287)/HT
PY=lambda y:.5-(y+PT)/HT
PW_,PH_=2064,1924   # sticker print, same frame as the photo
WW,WH_=2880,1620;WSZ=(3.60,2.025)   # wall print and its size
# ---------- shaders
BLU='uniform vec4 uBl;float blr(){return max(uBias,log2(max(1.,uBl.x+uBl.y*length(gl_FragCoord.xy-uBl.zw*.5)/uBl.w*2.))-.1);}\n'
SHD='float shd(vec3 p,float b){return shj(uShK,uLVP,p,b,.010);}\n'
MATS['pst']='''uniform vec4 uWrap,uSw,uHt,uHu,uGl;uniform float uFl,uTh,uBias;'''+BLU+SHD+'''
vec2 rip(vec4 h){vec2 d=(U-h.xy)*vec2(1.0729,1.);float r=length(d)+1e-5;float w=h.z*exp(-pow((r-h.w)/.034,2.));return d/r*w*vec2(.932,1.);}
void mat_(inout Mat m){float bb=blr();vec4 k=texture(uWeave,U);vec2 dw=(rip(uHt)+rip(uHu))*smoothstep(.2,.8,texture(uWeave,U,3.).a);vec4 a=texture(uTex,U);if(a.a<uTh)discard;vec2 v=U-dw;k=texture(uWeave,v);
 vec3 ph=texture(uTex,v,bb).rgb;vec3 n=normalize(N);float l=dot(n,normalize(vec3(uSw.x,.35,.8)));float ds=1.6*k.r;
 vec4 s=texture(uTexB,v+(k.gb-.5)*16./vec2(1722.,1605.),bb);float sa=s.a*k.a;float g=smoothstep(.10,.0,abs(v.x*.8+v.y*.45-uGl.x))*uGl.y;
 vec3 sc=s.rgb*ds*(.70+.30*smoothstep(0.,.55,X.r))*(.60+.48*l)/(.80+.26*l)+vec3(.9)*pow(clamp(ds-.62,0.,1.),2.)*.16+g*vec3(1.,.97,.9)*ds*.22;
 vec3 c=mix(ph,sc,sa)*.95*(.80+.26*l+uFl)*mix(1.,mix(.46,1.,shd(P,.0062)),k.a);
 float e=smoothstep(.98,.25,X.r);c+=uWrap.rgb*e*uWrap.w*.34*(.30+.70*smoothstep(-.2,.7,n.y+.3*n.x))*(1.-.55*sa);m.a=1.;m.n=vec3(0.,0.,-.99);m.base=vec3(0);m.ao=0.;m.sheen=0.;m.rough=1.;m.emit=c;}'''
# vinyl in the air / its last corner still peeled. uPl: curl, side, fold line, 1 = only the lifted part
MATS['fst']='''uniform vec4 uSw,uPl;uniform float uFl,uTh,uBias,uOn;uniform mat4 uBI;'''+BLU+'''
void mat_(inout Mat m){vec2 q=vec2(U.x-.5,.5-U.y);if(uPl.w>.5&&dot(q,vec2(uPl.y*.86,.51))<uPl.z-.006)discard;vec4 t=texture(uTex,U,blr());if(t.a<uTh)discard;m.a=1.;vec3 n=m.n;float l=dot(n,normalize(vec3(uSw.x,.35,.8)));vec3 L=normalize(uKeyPos-P),v=normalize(uCam-P);float sp=pow(max(dot(n,normalize(L+v)),0.),38.);
 vec3 c=gl_FrontFacing?t.rgb:vec3(.70,.69,.66)*(.80+.2*vn(U*vec2(9.,240.)));vec4 b=uBI*vec4(P,1.);float ds=texture(uWeave,vec2(b.x/1.0729+.5,.5-b.y)).r*1.6;
 c=c*mix(.42+.60*max(l,0.),ds*.95*(.80+.26*l+uFl),uOn*(gl_FrontFacing?1.:0.))+vec3(1.,.98,.94)*sp*.50;m.n=vec3(0.,0.,-.99);m.base=vec3(0);m.ao=0.;m.sheen=0.;m.rough=1.;m.emit=c;}'''
MATS['vlt']='''uniform float uTh,uBias;'''+BLU+'''void mat_(inout Mat m){vec4 t=texture(uTex,U,blr());if(t.a<uTh)discard;m.a=1.;m.n*=.9997;m.base=gl_FrontFacing?t.rgb*.54:vec3(.40,.39,.37);m.emit=gl_FrontFacing?t.rgb*.14:vec3(0);m.rough=.42;m.sheen=0.;m.ao=1.;}'''
MATS['wll']='''uniform float uBias;uniform vec4 uTn;'''+BLU+SHD+'''void mat_(inout Mat m){vec4 t=texture(uTex,(P.xy-vec2(0.,.05))/vec2(3.60,-2.025)+.5,blr());t.a*=uTn.w;m.a=1.;m.n*=.9997;m.rough=1.;m.sheen=0.;m.ao=1.;m.base*=1.-t.a;m.emit=mix(t.rgb,uTn.rgb,.16)*t.a*.84*mix(.50,1.,shd(P,.0008));}'''
PEEL='void deform(inout vec3 q,inout vec3 m){vec2 n=vec2(uBend.y*.86,.51);float s=dot(q.xy,n)-uBend.z;if(s>0.&&uBend.x>.02){float r=1./uBend.x,a=min(s/r,2.7),s1=a*r,d=s-r*sin(a)-(s-s1)*cos(a);q.xy-=n*d;q.z+=r*(1.-cos(a))+(s-s1)*sin(a);m=normalize(vec3(-n*sin(a),cos(a)));}}'
# ---------- letters: die-cut vinyl, glyph fitted to a given shape; own Y with a long stem
def glyph(ch,asp,h=560.):
    w=h*asp;p=skia.Path()
    if ch=='Y':
        for i,(x,y) in enumerate([(0,0),(.345,0),(.50,.285),(.655,0),(1,0),(.665,.545),(.665,1),(.335,1),(.335,.545)]):(p.lineTo if i else p.moveTo)(x*w,y*h)
        p.close();return p
    q,b,_=sk.glyph('dela',ch);m=skia.Matrix();m.setRectToRect(b,skia.Rect.MakeWH(w,h),skia.Matrix.kFill_ScaleToFit);q.transform(m,p);return p
def vinyl(E,ch,asp,col,edge=(.95,.94,.92)):
    n=f'vy_{ch}_{asp:.2f}_{abs(hash(tuple(col)))%9999}';h=560.;pad=58;W,H=int(h*asp+2*pad),int(h+2*pad)
    if n not in E.texs:
        s=sk.Surf(W,H);c=s.c;c.clear(0);p=glyph(ch,asp,h);p.offset(pad,pad);o=sk.P(edge,1,stroke=92);c.drawPath(p,o);c.drawPath(p,sk.P(edge));z=(s.np()[...,3]<128).astype('u1');cv2.floodFill(z,None,(0,0),0);z.any() and c.drawImage(skia.Image.fromarray(np.ascontiguousarray((cv2.dilate(z,np.ones((5,5),'u1'))[...,None]*(np.array(sk.col(edge))*255).astype('u1')).astype('u1')),skia.kRGBA_8888_ColorType),0,0);c.drawPath(p,sk.P(col));c.save();c.clipPath(p,doAntiAlias=True);q=skia.Path();q.moveTo(0,0);q.lineTo(W*.74,0);q.lineTo(W*.26,H);q.lineTo(0,H);q.close();c.drawPath(q,sk.P(tuple(np.minimum(1,np.array(col)+.085))));c.restore();E.tex(n,sk.straight(s.np()),wrap=False)
    return n,W/h,H/h
NARROW={'I':.62,'W':1.22,'E':.90,'T':.96}
def row(word,h,asp,x0,y0,gap=.05,jit=.02,rt=.07,seed=0,x1=None):
    """letters left to right from x0 (to x1 if given: the shape of the letters is fitted); units: frame heights from the middle"""
    a=np.array([asp*NARROW.get(c,1.) for c in word])
    if x1 is not None:a*=((x1-x0)/h-gap*(len(word)-1))/a.sum()
    x=x0;o=[]
    for i,c in enumerate(word):w=a[i]*h;j=1 if (i+seed)%2 else -1;o.append((c,round(float(a[i]),2),x+w/2,y0+jit*j,h,rt*j*(.6+.8*hash1(i*3.1+seed+7))));x+=w+gap*h
    return o
def arc(word,h,asp,cx,cy,a,b,span):
    th=np.linspace(-math.radians(span),math.radians(span),400);X=a*np.sin(th);Y=b*np.cos(th);L=np.concatenate([[0],np.cumsum(np.hypot(np.diff(X),np.diff(Y)))]);w=np.array([asp*NARROW.get(c,1.)*h for c in word]);g=(L[-1]-w.sum())/(len(word)-1);p=0;o=[]
    for i,c in enumerate(word):m=p+w[i]/2;p+=w[i]+g;x=np.interp(m,L,X);y=np.interp(m,L,Y);tx=np.interp(m+.02,L,X)-np.interp(m-.02,L,X);ty=np.interp(m+.02,L,Y)-np.interp(m-.02,L,Y);o.append((c,round(asp*NARROW.get(c,1.),2),cx+x,cy+y,h,math.atan2(ty,tx)))
    return o
LAY={0:row('YO',.39,.66,-.738,.188,jit=.012,seed=1,x1=-.232)+row('UR',.39,.66,.262,.188,jit=.012,seed=1,x1=.738),
 1:arc('STICKERS',.213,.93,0.,-.35,.676,.645,80),
 2:row('STICK',.36,.62,-.742,.10,gap=.03,jit=.035,seed=1,x1=.10),
 3:row('I',.56,.55,-.722,.080,rt=.05,seed=0)+row('T',.55,.84,.258,.080,rt=.05,seed=1),
 4:row('EVERY',.285,.66,-.050,.262,gap=.02,jit=.012,rt=.05,x1=.752),
 5:row('WHERE',.285,.66,.000,-.070,gap=.02,jit=.012,rt=.05,seed=1,x1=.752)}
ZW=(.50,.50,.50,.50,.50,.50)
class Stick:
    def __init__(s,E):
        s.E=E;s.m=ppl.person(E,F);m=cv2.imread(C_+F+'_m.png',-1);E.tex('stk_map',m[...,[2,1,0,3]].copy(),srgb8=False,wrap=False);s.lab=cv2.imread(C_+F+'_p.png',0)
        X,Y,q=grid(20,20,1,1);s.q=Mesh(E,np.stack([X,Y,0*X],-1).reshape(-1,3),np.tile([0,0,1.],(X.size,1)),q,np.stack([X+.5,.5-Y],-1).reshape(-1,2));s.w=quad(E);s.im={};s.sh={}
        for k in STK:
            a=sticker(k)
            if 'st_'+k not in E.texs:E.tex('st_'+k,a,wrap=False)
            pm=np.dstack([(a[...,:3]*(a[...,3:]/255.)).astype('u1'),a[...,3]]);s.im[k]=skia.Image.fromarray(np.ascontiguousarray(pm),skia.kRGBA_8888_ColorType)
            b=np.zeros((640,640,4),'u1');b[64:576,64:576,3]=a[...,3];b[...,3]=(cv2.GaussianBlur(b[...,3],(0,0),13)*.62).astype('u1');s.sh[k]=skia.Image.fromarray(np.ascontiguousarray(b),skia.kRGBA_8888_ColorType)
        B=np.load(C_+F+'_b.npy');s.st=[(n,PX(x),PY(y),w,r,p,max(.02,.25*i),0) for i,(n,x,y,w,r,p) in enumerate(HERO)]   # kind, x, y, width, turn, piece, hit, flies in?
        fl_={}
        for n,x,y,w,r,p,wv,ins in B:   # two of every wave come past the lens (only ones that end whole on one piece of cloth), 2: lands with a lifted corner, 3: part of it is hidden, it just pops on
            big=w>.25;k=fl_.get(wv,0);f_=1 if big or (ins>.985 and k<2 and w>.10) else 2 if ins>.985 else 3;fl_[wv]=k+(f_==1 and not big);s.st.append((STK[int(n)],(x-.5)*AS,.5-y,w,r,int(p),WV[int(wv)],f_))
        z,_=s.m.zf;s.Z=lambda x,y:float(z[int(np.clip((.5-y)*399,0,399)),int(np.clip((x/AS+.5)*(z.shape[1]-1),0,z.shape[1]-1))])
        k=PH_/HT;pp=lambda q:s._poly([(x*k,(y+PT)*k) for x,y in q]);s.cl={2:pp(SL),3:pp(SR),4:pp([(0,-60)]+[(0,HB[0][1])]+HB+[(574,HB[-1][1]),(574,-60)])};s.sf=sk.Surf(PW_,PH_);s.wl=sk.Surf(WW,WH_)
        rg=np.random.default_rng(5);gp=[(i,j) for i in range(21) for j in range(12)];rg.shuffle(gp);s.wall=[];pk=[]
        for i,(a,b) in enumerate(gp):c=[k for k in STK if k not in pk[-3:]];n=c[rg.integers(len(c))];pk.append(n);s.wall.append((n,(a+.5+rg.uniform(-.22,.22)+.5*(b%2))/21,(b+.5+rg.uniform(-.22,.22))/12,rg.uniform(.17,.235),rg.uniform(-35,35),2.0+.125*(i*12//len(gp))))
        for k,L in LAY.items():
            for c,a,*_ in L:vinyl(E,c,a,BG[k][3]);k==4 and vinyl(E,c,a,RED)
        E.weave('canvas')
    def _poly(s,q):p=skia.Path();[p.lineTo(*z) if i else p.moveTo(*z) for i,z in enumerate(q)];p.close();return p
    # ---------- camera: photo height in frame heights, photo point in the middle of the frame
    def base(s,t):
        k=sum(t>=b[0]-1e-4 for b in BG)-1;q=t-BG[k][0];kick=math.exp(-q*13);yaw=0.;roll=0.;pit=0.
        if k==0:
            u=eo(q/.24,3);S=mix(.80,1.28,u)+.03*q;x=mix(-.030,-.058,u);y=.5-.462/S;yaw=mix(-.20,.02,eo(q/.5,2))+.10*q;roll=.05*(1-u)-.02*q
            for i,(n,hx,hy,*_) in enumerate(s.st[:4]):
                g=t-.25*i
                if g>=0:x+=.020*math.exp(-g*9)*np.sign(hx+.06)*(1-math.exp(-g*60));S+=.030*math.exp(-g*13);y=.5-.462/S
        elif k==1:u=eo(q/.22,4);S=mix(1.36,.800,u)+.02*q+.05*math.exp(-q*9)*math.sin(q*24)*(q<.4);x=mix(-.06,-.030,u);y=.157;yaw=mix(.10,-.17,eo(q/.3,2))+.30*ss(.1,1.,q);roll=-.05*(1-u)+.015*math.sin(q*4)
        elif k==2:S=1.13+.05*q;x=-.372;y=.5-.460/S;yaw=.13-.16*q;roll=-.035*kick+.012
        elif k==3:S=1.30+.28*math.exp(-q*16)+.05*q;x=-.045;y=.5-.462/(1.30+.05*q);yaw=-.12+.40*q;roll=.06*kick-.015
        else:
            q0=t-3.;S=1.20+.05*q0;x=.335;y=.5-.460/S;yaw=-.16+.26*q0;roll=.04*math.exp(-q0*12)-.01
            if k==5:
                S+=.04*math.exp(-q*14);roll-=.05*kick;g=t-WV[11]
                if g>=0:S+=.05*math.exp(-g*13);roll+=.030*math.exp(-g*11)*math.cos(g*30)   # the big one lands
        y=max(y,-.488+.5/S+.55*abs(math.sin(roll)));return S,x,y,yaw,pit,roll
    def cam(s,t):
        S,x,y,yaw,pit,roll=s.base(min(t,3.72) if t>=3.72 else t)
        if 1.86<t<2.:u=pr(1.86,2.,t);x-=.80*ei(u,3);roll+=.05*u
        elif 2.<=t<2.3:u=pr(2.,2.24,t);x+=.86*(1-eo(u,3.4))
        elif 2.88<t<3.:u=pr(2.88,3.,t);x+=.80*ei(u,3);roll-=.05*u
        elif 3.<=t<3.25:u=pr(3.,3.23,t);x-=.86*(1-eo(u,3.4))
        if t>=3.72:
            u=pr(3.72,4.,t);b=s.st[-1];v=eio(pr(0,.62,u),2);x=mix(x,b[1]+.012,v);y=mix(y,b[2]+.01,v);S*=math.exp(1.95*ei(u,2.1));roll+=.60*ei(u,2.4);yaw*=1-v
        return S,x,y,yaw,pit,roll
    def frame(s,c):
        S,x,y,yaw,pit,roll=c;R=1/(2*TN*S);g=np.array([x,y,.03]);e=g+R*np.array([math.sin(yaw),math.sin(pit),math.cos(yaw)]);f=nz(g-e);r=nz(np.cross(f,(0,1,0)));u=np.cross(r,f)
        if roll:m=rot(f,roll)[:3,:3];r,u=m@r,m@u
        return e,g,r,u,f,R
    def body(s,t):
        """he sways a little and takes every slap"""
        h=[a[6] for a in s.st[:8]]+WV;g=0.;z=0.
        for i,b in enumerate(h):
            q=t-b
            if 0<=q<.6:a=(1. if i<8 or i==19 else .45);g+=a*(s.st[i][1]+.04 if i<8 else .12*(1 if i%2 else -1))*math.exp(-q*11)*math.sin(q*34);z+=a*math.exp(-q*12)*math.sin(q*30)
        return tr(0,-.5,0)@rz(-.10*g+.008*math.sin(t*2.3))@ry(.5*g)@sc(1+.004*z,1-.006*z,1)@tr(0,.5,-.02*z)
    # ---------- painting
    def lay(s,c,n,x,y,w,r,W,H,sd=1,cut=None,q=1.):
        c.save();c.translate(x,y);c.rotate(r);h=w/2;so=skia.SamplingOptions(skia.FilterMode.kLinear,skia.MipmapMode.kLinear);a=math.radians(r);d=w*.030;dx,dy=.5*d,d;ox,oy=dx*math.cos(a)+dy*math.sin(a),-dx*math.sin(a)+dy*math.cos(a)
        if cut is not None and cut<.68:
            nx,ny=sd*.86,-.51;tx,ty=-ny,nx;p=skia.Path();c0=cut*w;P0=(nx*c0,ny*c0);k=3*w;[(p.lineTo if i else p.moveTo)(P0[0]+tx*a_*k-nx*b_*k,P0[1]+ty*a_*k-ny*b_*k) for i,(a_,b_) in enumerate(((-1,0),(1,0),(1,1),(-1,1)))];p.close();c.clipPath(p,True)
        c.drawImageRect(s.sh[n],skia.Rect.MakeXYWH(ox-h*1.25,oy-h*1.25,w*1.25,w*1.25),so);c.drawImageRect(s.im[n],skia.Rect.MakeXYWH(-h,-h,w,w),so);c.restore()
    @staticmethod
    def pop(q,a):return 1+a*math.exp(-q*19)*math.cos(q*44)
    def fold(s,i,q):
        """where the last corner is still off the cloth, seconds after the hit"""
        k=s.st[i][7];d=.20 if k==0 else .12 if k<3 else -1.;return mix(.02,.69,eo(q/d,2)) if q<d else 9.
    def paint(s,E,t):
        c=s.sf.c;c.clear(0);k=PH_
        for i,(n,x,y,w,r,p,h,fl) in enumerate(s.st):
            q=t-h
            if q<0:continue
            c.save()
            if p in s.cl:c.clipPath(s.cl[p],True)
            if p in(1,2,3):c.clipPath(s.cl[4],skia.ClipOp.kDifference,True)
            if p==1:c.clipPath(s.cl[2],skia.ClipOp.kDifference,True);c.clipPath(s.cl[3],skia.ClipOp.kDifference,True)
            s.lay(c,n,(x/AS+.5)*PW_,(.5-y)*PH_,w*k*(s.pop(q,.13 if fl<2 else .10) if q<.4 else 1.),r,PW_,PH_,1 if i%2 else -1,s.fold(i,q));c.restore()
        E.tex('stk_print',sk.straight(s.sf.np()),wrap=False)
        if t>=2.:
            c=s.wl.c;c.clear(0);k=WW/WSZ[0]
            for n,x,y,w,r,h in s.wall:
                q=t-h
                if q<0:continue
                W=w*k*s.pop(q,.22)*(1.15 if q<.03 else 1.)
                for ox in((0,-WW) if x>.9 else (0,WW) if x<.1 else (0,)):
                    for oy in((0,-WH_) if y>.88 else (0,WH_) if y<.12 else (0,)):s.lay(c,n,x*WW+ox,y*WH_+oy,W,r,WW,WH_)
            E.tex('stk_wall',sk.straight(s.wl.np()),wrap=True)
    def speed(s,t):
        """how far the picture moves between two passes, in pixels: pan and zoom"""
        d=.004;a,b=s.cam(max(0,t-d)),s.cam(t)
        for c in CUTS:
            if t-d<c<=t:b=s.cam(t+d);a=s.cam(t)
        sh=EXPO*.55/30/max(1,getattr(s,'N',24))*1080/d;return math.hypot((b[1]-a[1])*a[0],(b[2]-a[2])*a[0])*sh,.5*math.hypot(b[0]/a[0]-1,b[5]-a[5])*sh
    def __call__(s,E,t):
        t=E.ft+(t-E.ft)*EXPO;tf=E.ft+(t-E.ft)*.72   # shutter a little shorter than the film's, vinyl in the air shorter still
        E.defaults();E.wv=E.texs['stk_map'];k=sum(t>=b[0]-1e-4 for b in BG)-1;tb,bg,wd,fc=BG[k];q=t-tb;fl=math.exp(-q*16)
        cm=s.cam(t);e,g,r,u,f,R=s.frame(cm);S,_,_,yaw,_,roll=cm;E.cam(e,g,fov=FOV,focus=R-.03,ap=.0045,near=.03,far=30,roll=roll)
        E.u.update(uKeyPos=(-1.5,1.9,2.3),uKeyCol=(2.05,2.,1.9),uAmb=.66,uSky=.68,uRim=(0,0,0));E.keyc=(g[0]*.8,0,-.25);E.keyr=1.30;E.keysize=.22;E.skyr=1.6
        if E.si==0:
            s.N=max(6,getattr(s,'NN',24));s.paint(E,E.ft);pa,zo=s.speed(E.ft);h_=E.H/1080;s.bv=(pa*1.35*h_,zo*1.35*h_,E.W,E.H)
        bv=s.bv;th=.03+.94*((E.si*.6180339887+.31)%1.);B=np.array(bg)
        # ---- him, and what already sticks to him
        M=s.body(t);BI=np.linalg.inv(M);rp=[(0,0,0,9.),(0,0,0,9.)]
        for a in s.st[:8]+[s.st[-1]]:
            d=t-a[6]
            if 0<=d<.30:rp[0]=(a[1]/AS+.5,.5-a[2],.0095*(1-d/.30),.03+d*1.5)
        i=int((t-2.)/.125) if 2.<=t<3.6 else -1
        if 0<=i<12:
            d=t-WV[i];c=[a for a in s.st[8:] if a[6]==WV[i]]
            if d<.2:rp[1]=(c[0][1]/AS+.5,.5-c[0][2],.006*(1-d/.2),.03+d*1.6)
        gl=(-.2+1.9*pr(3.42,3.74,t),1.) if t>3.42 else (-.2+1.9*pr(1.25,1.7,t),.7) if 1.25<t<1.7 else (9.,0.)
        E.draw(s.m,'pst',M,cut=.5,tex='pp_'+F,texb='stk_print',uTh=th,uBias=0.,uBl=bv,uWrap=tuple(B)+(.26,),uSw=(-.7+.5*math.sin(t*1.7),0,0,0),uFl=.30*fl,uHt=rp[0],uHu=rp[1],uGl=gl+(0,0),uAlpha=1.,uSpec=0.)
        # ---- vinyl in the air, then its last corner
        for i,(n,x,y,w,ro,p,h,kind) in enumerate(s.st):
            d=t-h;D=(.25,.21,0.,0.)[kind];sd=1 if i%2 else -1;tex='st_'+n;z=s.Z(x,y)
            if h-D<t<h and D:
                v=pr(h-D,h,tf);w_=v**1.55;p1=(M@np.array([x,y,z+.012,1]))[:3];S1=1 if i%3 else -1;S1=np.sign(x+.04) if kind==0 else S1;off=1.0+.25*hash1(i*2.3)
                p0=e+f*(.34 if w<.25 else .45)+r*S1*(.27*off+.3*w)+u*(.16*(hash1(i*7.7)-.35));pj=lambda P_:np.array([(P_-e)@r,(P_-e)@u,w])/max(.08,(P_-e)@f)/(2*TN)*1080;P=mix(p0,p1,w_);a=1-v;v2=min(1.,v+.01)
                stp=pj(P)-pj(mix(p0,p1,v2**1.55));px=np.linalg.norm(stp)/max(1e-3,v2-v)*(EXPO*.72*.55/30/D)/s.N;tp=pj(P)[2];bi=min(4.6,math.log2(max(1.,px*512./tp)))-max(0.,math.log2(512./tp))
                Mq=tr(*P)@rz(-math.radians(ro)*w_+1.7*a*S1)@ry(.95*a*S1)@rx(-.75*a)@sc(w*(1+.10*a));bd=(2.3*a**.8+.02,sd,mix(-.42,.05,v),0)
                E.draw(s.q,'fst',Mq,deform=PEEL,tex=tex,cut=.5,uTh=th,uBias=max(0.,bi),uBl=(0,0,1,1),uBend=bd,uPl=(0,0,0,0),uSw=(-.7,0,0,0),uFl=0.,uBI=BI,uOn=ss(.8,1.,v)*.8,uSpec=0.)
            elif 0<=d<.22:
                fo=s.fold(i,d)
                if fo<.68:E.draw(s.q,'fst',M@tr(x,y,z+.0035)@rz(-math.radians(ro))@sc(w*s.pop(d,.13 if kind<2 else .10)),deform=PEEL,tex=tex,cut=.5,uTh=th,uBias=0.,uBl=bv,uBend=(3.4,sd,fo,0),uPl=(3.4,sd,fo,1.),uSw=(-.7,0,0,0),uFl=.30*fl,uBI=BI,uOn=1.,uSpec=0.)
        # ---- the word: vinyl letters on the wall behind him, always whole in the frame
        s.word(E,t,k,bv,th,tf)
        E.draw(s.w,'wll',tr(g[0],g[1],-.80)@sc(9,6,1),tex='stk_wall' if t>=2. else None,uBase=tuple(B*.66*(1+.35*fl)),uTn=tuple(B)+(1. if t>=2. else 0.,),uBias=0.,uBl=bv,uRough=1.,uSpec=0.,cast=False)
        return tuple(B*.9)
    def word(s,E,t,k,bv,th,tf):
        for kk in((4,5) if k==5 else (k,)):
            tb=BG[kk][0];col=RED if k==5 else BG[kk][3];e,g,r,u,f,R=s.frame(s.base(min(t,3.72)));D=R+ZW[kk];hw=2*D*TN;W=np.eye(4);W[:3,0],W[:3,1],W[:3,2]=r,u,-f
            for i,(ch,a,x,y,h,ro) in enumerate(LAY[kk]):
                d=tf-(tb+.03*i+.012)
                if d<-.11:continue
                v=pr(-.11,0,d);w_=v**1.5;n,wa,ha=vinyl(E,ch,a,col);j=1 if (i+kk)%2 else -1;q=max(0,d);sx={2:-1,4:1,5:1}.get(kk,1 if x>0 else -1);bn=1+.10*math.exp(-q*17)*math.cos(q*46) if d>=0 else mix(1.5,1.,w_);fo=mix(-.1,.69,eo(q/.16,2)) if d>=0 else mix(-.45,-.1,v)
                P=e+f*(D-.17*(1-w_)-.004*i)+r*(x*hw+sx*.22*(1-w_))+u*(y*hw+.12*(1-w_));wig=.012*math.sin(t*7+i*1.9)
                E.draw(s.q,'vlt',tr(*P)@W@rz(ro+wig+(1-w_)*.9*j)@ry(.8*(1-w_)*sx)@sc(h*hw*wa*bn,h*hw*ha*bn,h*hw*bn),deform=PEEL,tex=n,cut=.5,uTh=th,uBias=0.,uBl=bv,uBend=(mix(3.6,1.8,v),j,fo,0) if fo<.68 else (0,1,9,0),uSpec=1.1,uRough=.3)
_s={}
def stick(E,t,nn=24):
    if E not in _s:_s[E]=Stick(E)
    s=_s[E];s.NN=nn;return s(E,t)
def n(t):
    """passes for this part: more in the whips, the snap back and the dive"""
    if t<.26 or 1.<=t<1.2:return 36
    if 1.88<=t<2.16 or 2.89<=t<3.17 or t>=3.78:return 56
    return 32 if t>=2. else 28
class Shot:   # preview on its own
    DUR=4.;N=24;ENV='studio';SHUT=.55;SHJ=.014;CLEAN=1.;CUTS=CUTS
    def __init__(s,E):pass
    def n(s,t):return n(t)
    def __call__(s,E,t):return stick(E,t,getattr(s,'Nn',24))
def post(a,t):return srgb(tone(bloom(a,.05,.9),.76))
