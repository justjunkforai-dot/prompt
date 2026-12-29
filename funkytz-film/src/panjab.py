"""24-26 s: the needle sews the outline of Panjab on the brand's own map tee, roses bloom on every beat, then two real people wear it"""
from type3d import *
from tee import word
import ppl,needle,sys
from ppl import put,person,L
F0,F1='panjab-map-premium-tee_0','panjab-map-premium-tee_2'
CR=(460,500,384,552);PH=1280.;PW=960.   # the print inside the photo (x,y,w,h)
def prep(E):
    """print, the same cloth without it, bloom order and outline"""
    f=T+'/panjab.npz'
    if not os.path.exists(f) or (os.path.exists(S+'/assets/ppl/pj_x4.png') and os.path.getmtime(f)<os.path.getmtime(S+'/assets/ppl/pj_x4.png')):
        x,y,w,h=CR;src=cv2.imread(ppl.CUT+F0+'_c.png');a=src[y:y+h,x:x+w];big=S+'/assets/ppl/pj_x4.png';K=4
        A=cv2.imread(big) if os.path.exists(big) else cv2.resize(a,None,fx=K,fy=K,interpolation=cv2.INTER_LANCZOS4)
        B=cv2.resize(A,(w*2,h*2),interpolation=cv2.INTER_AREA);W_=(B.min(2)>158).astype('u1');W_=cv2.morphologyEx(W_,cv2.MORPH_CLOSE,cv2.getStructuringElement(cv2.MORPH_ELLIPSE,(9,9)));ff=np.zeros((h*2+2,w*2+2),'u1');ff[1:-1,1:-1]=W_;g=W_.copy()*255
        for sd in((4,4),(4,h*2-5),(w*2-5,h*2-5),(w*2-5,4)):cv2.floodFill(g,ff,sd,128)
        M=(g!=128).astype('u1');M=cv2.morphologyEx(M,cv2.MORPH_OPEN,np.ones((3,3),'u1'));cs,_=cv2.findContours(M,cv2.RETR_EXTERNAL,cv2.CHAIN_APPROX_NONE);c=max(cs,key=cv2.contourArea);M=np.zeros_like(M);cv2.drawContours(M,[c],-1,1,-1);M=(cv2.resize(M.astype('f4'),(w,h),interpolation=cv2.INTER_AREA)>.2).astype('u1');c=c.astype('f4')/2
        # cloth without the print: smooth light from inpainting, weave borrowed from below and beside
        D=cv2.dilate(M,np.ones((11,11)));low=cv2.inpaint(cv2.GaussianBlur(a,(0,0),3),D,9,cv2.INPAINT_TELEA);low=cv2.GaussianBlur(low,(0,0),9).astype('f4')
        q=src[1010:1130,420:760].astype('f4');q=q-cv2.GaussianBlur(q,(0,0),9);q=np.vstack([q,q[::-1]]*3)[:h];q=np.hstack([q,q[:,::-1]])[:,:w];al=cv2.GaussianBlur(D.astype('f4'),(0,0),2.5)[...,None]
        pl=(cv2.resize(low+q,(w*K,h*K),interpolation=cv2.INTER_CUBIC));AL=cv2.resize(al,(w*K,h*K))[...,None];P=(A*(1-AL)+pl*AL).clip(0,255).astype('u1')
        p=c[:,0,:].astype('f4');i0=np.argmin(p[:,1]);p=np.roll(p,-i0,0);from scipy.ndimage import gaussian_filter1d as gf;p=gf(p,3.,axis=0,mode='wrap')
        d=np.r_[0,np.cumsum(np.linalg.norm(np.diff(p,axis=0),axis=1))];u=np.linspace(0,d[-1],1400);p=np.stack([np.interp(u,d,p[:,j]) for j in(0,1)],1)
        # bloom time: on the outline it is the moment the needle passes, inside it is spread smoothly
        q_=2;hh,ww=h//q_,w//q_;B=np.zeros((hh,ww),'f4');fx=np.zeros((hh,ww),bool);ii=np.arange(1400)/1399.
        for (x_,y_),v in zip(p/q_,ii):B[int(np.clip(y_,0,hh-1)),int(np.clip(x_,0,ww-1))]=v;fx[int(np.clip(y_,0,hh-1)),int(np.clip(x_,0,ww-1))]=1
        U_=np.where(fx,B,.5);ks=np.array([[0,.25,0],[.25,0,.25],[0,.25,0]],'f4')
        for _ in range(9000):U_=np.where(fx,B,cv2.filter2D(U_,-1,ks,borderType=cv2.BORDER_REPLICATE))
        R=cv2.GaussianBlur(cv2.resize(U_.astype('f4'),(w,h)),(0,0),1.5)*.90
        ed=cv2.distanceTransform(cv2.copyMakeBorder(np.ones((h-2,w-2),'u1'),1,1,1,1,cv2.BORDER_CONSTANT),cv2.DIST_L2,5);mt=cv2.imread(ppl.CUT+F0+'_i.png',0);mt=cv2.resize(mt,(src.shape[1],src.shape[0]))[y:y+h,x:x+w]/255.;mt=cv2.erode(np.maximum(cv2.morphologyEx((mt>.6).astype('u1'),cv2.MORPH_CLOSE,np.ones((9,9),'u1')),cv2.dilate(M,np.ones((21,21),'u1'))).astype('f4'),np.ones((5,5)));ed=np.clip(ed/14.,0,1).astype('f4')*cv2.GaussianBlur(mt,(0,0),1.5)
        np.savez(f,A=A,P=P,R=R,ed=ed,p=p,M=M)
    z=np.load(f);h4,w4=z['A'].shape[:2];R=cv2.resize(z['R'],(w4,h4));ed=cv2.resize(z['ed'],(w4,h4))
    E.tex('pj_a',np.dstack([z['A'][...,::-1],(R*255).clip(0,255).astype('u1')]),wrap=False);E.tex('pj_b',np.dstack([z['P'][...,::-1],(ed*255).astype('u1')]),wrap=False);return z['p']
MATS['pj']='''void mat_(inout Mat m){vec4 a=texture(uTex,U),b=texture(uTexB,U);float g=vn(U*vec2(90.,130.))*.035+vn(U*vec2(300.,420.))*.02;float r=uP0.x-(a.a+g);float k=smoothstep(0.,.012,r);
float e=exp(-pow((r-.004)/.010,2.))*step(-.03,r)*clamp(length(a.rgb-b.rgb)*3.-.15,0.,1.);vec3 c=mix(b.rgb,a.rgb*(1.+uP0.y*exp(-max(r,0.)*18.)*step(0.,r)),k)+vec3(1.,.62,.30)*e*.9*uP0.z;
float l=.80+.26*dot(normalize(N),normalize(vec3(uP1.x,.35,.8)));m.a=b.a*uAlpha;m.base=vec3(0);m.ao=0.;m.sheen=0.;m.rough=1.;m.emit=c*l*uP1.y;}'''
class Panjab:
    CUTS=[0.,1.]
    def __init__(s,E):
        s.w=quad(E);s.p=prep(E);s.m=person(E,F0);person(E,F1);word(E,'PANJAB','PANJAB ');s.nd=needle.build(E);s.th=Tube(E,1400,8);s.tl=Tube(E,160,8);E.env('studio');E.env('dark')
        Z,asp=s.m.zf;H,W=Z.shape
        def zat(x,y):return cv2.remap(Z,((np.asarray(x)/asp+.5)*(W-1)).astype('f4').reshape(-1,1),((.5-np.asarray(y))*(H-1)).astype('f4').reshape(-1,1),cv2.INTER_LINEAR).ravel()
        s.zat=zat;x=(CR[0]+s.p[:,0]-PW/2)/PH;y=.5-(CR[1]+s.p[:,1])/PH;s.o=np.stack([x,y,zat(x,y)+.0085],1)
        cx,cy=(CR[0]+CR[2]/2-PW/2)/PH,.5-(CR[1]+CR[3]/2)/PH;s.c=np.array([cx,cy,float(zat([cx],[cy])[0])]);w,h=CR[2]/PH,CR[3]/PH;X,Y,I=grid(60,86,w,h);s.pm=Mesh(E,np.stack([X.ravel()+cx,Y.ravel()+cy,zat(X.ravel()+cx,Y.ravel()+cy)+.0065],-1),np.tile([0,0,1.],(X.size,1)),I,np.stack([X/w+.5,.5-Y/h],-1).reshape(-1,2))
        from scipy.ndimage import gaussian_filter1d as gf;s.os=gf(s.o,110,axis=0,mode='wrap');s.oh=gf(s.o,9,axis=0,mode='wrap')
    def lights(s,E,V=1.):
        E.env('studio');E.u.update(uKeyPos=(-1.6*V,1.5*V,2.2*V),uKeyCol=(2.05,2.,1.9),uAmb=.66,uSky=.6,uRim=(0,0,0));E.keyc=(0,0,-.2);E.keyr=1.35*V;E.keysize=.16;E.skyr=1.4*V
    def head(s,t):
        """0..1 along the outline; every beat ends a quarter with a snap"""
        b=min(3,int(t/.25));u=cl(t/.25-b,0,1);return min(1.,(b+.55*u+.45*eio(u,2.))/4.)
    def sew(s,E,t):
        E.defaults();s.lights(E,.45);h=s.head(t);i=h*(len(s.o)-1);at=lambda C,i:np.array([np.interp(i%len(C),np.arange(len(C)),C[:,j]) for j in range(3)])
        b=int(t/.25);q=t-b*.25;kick=math.exp(-q*14)*(t>=.0);tip=at(s.o,i);f=at(s.os,i+40)*.80+tip*.05+s.c*.15;pull=eio(pr(.52,1.,t),2.);a=-.55+1.1*t;R=mix(.205,.46,pull)-.018*kick
        e=f+np.array([math.sin(a)*.62*R+.02,-.42*R*(1-pull),R]);g=mix(f,s.c+np.array([0,0,0]),pull);E.cam(e,g,fov=40,focus=np.linalg.norm(e-tip)*(1-pull)+np.linalg.norm(e-g)*pull,ap=.0042*(1-pull*.6),near=.01,far=8,roll=-.30+.36*t+.05*kick*(1 if b%2 else -1))
        E.keyc=tuple(f);E.keyr=.55;E.u.update(uKeyPos=tuple(f+np.array([-.7,.7,.9])))
        put(E,F0,np.eye(4),wrap=GOLD,sw=-.7+1.2*t,wr=.0,cast=True)
        E.draw(s.pm,'pj',tex='pj_a',texb='pj_b',blend=True,cast=False,uP0=(h*.96-.012+.06*ss(.93,1.,h),.9,1.-ss(.95,1.,t),0),uP1=(-.7+1.2*t,.95,0,0),uSpec=0.)
        E.draw(s.w,'wall',tr(0,0,-.62)@sc(5.2,3.2,1),tex='w_PANJAB',uBase=tuple(np.array(L(GOLD))),uInk=L(MAROON),uSpec=0.,uP0=(5.2,3.2,1,0),uRow=(.44,E.asp['w_PANJAB'],.55*(t-1.)+.1,.5),uSky=.12,cast=False,uRim=(0,0,0))
        n=max(3,int(i)+1);p=s.o.copy();p[n:]=p[n-1];p[:,2]+=.0012*np.sin(np.arange(len(p))*.42)
        if E.si%4==0:s.th.set(p,.00165)
        E.draw(s.th,'thread',uBase=tuple(np.array(CREAM)*.92),uRough=.6,uSheen=.4,uP0=(3,260.,9000,0),uSpec=.4)
        up=.5-.5*math.cos(t*8*math.pi);d=at(s.os,i+30)-at(s.os,i-30);d/=np.linalg.norm(d)+1e-9;tp=at(s.oh,i)*.6+tip*.4+np.array([0,0,.001+.007*up]);ro_=-.30+.36*t;L_=mix(.105,.150,pull);v_=np.array([math.cos(.95+ro_+.10*d[0]),math.sin(.95+ro_+.10*d[1]),.52+.10*up]);ey=tp+v_/np.linalg.norm(v_)*L_
        E.draw(s.nd,'steel',needle.place(tp,tp+(ey-tp))@sc(1,1.9,1.9),uBase=(.86,.86,.88),uRough=.17,uMetal=1.,ENV='dark',uAmb=1.7)
        eh=tp+(ey-tp)*.92;u=np.linspace(0,1,160)[:,None];pts=tip*(1-u)**3+3*(tip+np.array([-.002,-.002,.014]))*u*(1-u)**2+3*(eh+np.array([-.040,.004,.020]))*u*u*(1-u)+eh*u**3
        if E.si%4==0:s.tl.set(pts,.0011)
        E.draw(s.tl,'thread',uBase=tuple(np.array(CREAM)*.92),uRough=.6,uSheen=.4,uP0=(3,60.,1500,0));return tuple(np.array(GOLD)*.6)
    def wear(s,E,t):  # t 0..1
        E.defaults();D=1.494;s.lights(E);fl=math.exp(-t*13);two=eo(pr(.47,.64,t),3);f2=math.exp(-(t-.5)*13) if t>.5 else 0;dive=ei(pr(.76,.975,t),2.3)
        inn=eo(t/.16,3.4);z=mix(.52,D+.02,inn)-.12*pr(.1,.8,t)-.035*f2;yaw=mix(.30,-.10,eo(t/.5,2))+.10*t;h=1.12;x0=mix(.0,-.34,two)
        c=np.array([s.c[0]*h*(1-two*.0)+0,s.c[1]*h-.045,0]);g=mix(c,np.array([0,0,0]),inn);e=np.array([g[0]+math.sin(yaw)*z,g[1]+.02,math.cos(yaw)*z])
        q=np.array([x0-.03,-.425,.05]);e=mix(e,q+np.array([0,0,.055]),dive);g=mix(g,q-np.array([0,0,.3]),dive)
        E.cam(e,g,fov=37,focus=max(.05,mix(z-.05,.055,dive)),ap=.009*(1-dive*.7),near=.01,far=30,roll=.16*(1-inn)-.02+.05*f2-.25*dive)
        E.draw(s.w,'wall',tr(0,0,-.62)@sc(5.2,3.2,1),tex='w_PANJAB',uBase=tuple(np.array(L(GOLD))*(1+.5*fl+.3*f2)),uInk=L(MAROON),uSpec=0.,uP0=(5.2,3.2,1,0),uRow=(.44,E.asp['w_PANJAB'],.55*t+.1,.5),uSky=.12,cast=False,uRim=(0,0,0))
        put(E,F0,tr(x0,-.045,.03)@ry(.10*math.sin(t*3-.4)*(1-dive))@sc(h*(1+.03*fl)),wrap=GOLD,sw=-.7+2.*t,fl=.35*fl,wr=.26,gain=.98)
        if two>0:put(E,F1,tr(mix(1.35,.36,two),-.075,-.07)@ry(-.5*(1-two))@sc(1.12*(1+.03*f2)),wrap=GOLD,sw=.7-2.*t,fl=.35*f2,wr=.26,gain=1.12)
        return tuple(np.array(GOLD)*.6)
    def __call__(s,E,t):return s.sew(E,t) if t<1.-1e-5 else s.wear(E,t-1.)
def post(a,t):return srgb(tone(bloom(a,.05,.9),.74))
def npass(t):  # t 0..2
    return 56 if (1.<=t<1.13 or 1.47<=t<1.60 or t>1.86) else 30 if t<1. else 24
def shut(t):return .17 if t<1. else .42
class Shot:  # stand-alone preview
    DUR=2.;N=24;ENV='studio';SHUT=.55;CUTS=[1.]
    def __init__(s,E):s.p=Panjab(E)
    def __call__(s,E,t):return s.p(E,t)
