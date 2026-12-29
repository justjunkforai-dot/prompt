"""the rose of the film, second version: a thread-painted rose. Petals with rolled lips are laid out as shapes, each shape is filled with single
satin stitches that run the way the petal grows, long-and-short, in six reds; leaves are fishbone-stitched with a raised vein.
build(kind) -> dict(st Nx4, z Nx2, co Nx3, w N, un.. underlay, mask/height rasters) in artwork units (y up). kinds: std, chest, climb, pocket"""
import numpy as np,cv2,math
from scipy.ndimage import gaussian_filter1d as gf
REDS=np.array([(.050,.0010,.0075),(.145,.0016,.012),(.33,.0032,.018),(.58,.0100,.024),(.80,.040,.040),(.95,.150,.095)])   # wine .. coral (linear)
GRNS=np.array([(.0035,.030,.018),(.007,.062,.032),(.018,.120,.050),(.050,.205,.075),(.150,.330,.120)])
PX=420.;PIT=.0165;TW=.0215
rad=math.radians
def poly_mask(P,sz,o):
    m=np.zeros(sz,'u1');q=np.stack([(P[:,0]-o[0])*PX,(o[1]-P[:,1])*PX],1);cv2.fillPoly(m,[np.round(q*16).astype('i4')],1,cv2.LINE_8,4);return m>0
def arc(P):d=np.hypot(*np.diff(P,axis=0).T);return np.concatenate([[0],np.cumsum(d)])
def resample(P,n):l=arc(P);u=np.linspace(0,l[-1],n);return np.stack([np.interp(u,l,P[:,i]) for i in range(P.shape[1])],1)
def bez(q,n=80):
    u=np.linspace(0,1,n)[:,None];a,b,c,d=map(np.asarray,q);return a*(1-u)**3+3*b*u*(1-u)**2+3*c*u*u*(1-u)+d*u**3
def nrm(P):t=np.gradient(P,axis=0);t/=np.linalg.norm(t,axis=1,keepdims=True)+1e-9;return np.stack([-t[:,1],t[:,0]],1)
class Art:
    def __init__(s,seed=5):s.sh=[];s.rg=np.random.default_rng(seed);s.hs=seed+7
    # every shape: outline polygon + list of thread lines (A,B, optional bend) + tone function(u along, v across) + ramp
    def add(s,P,lines,tone,ramp,h=.03,lay=0.,seg=.30,occ=1.,w=TW,kind='',edge=0.):s.sh.append(dict(P=np.asarray(P),L=lines,tone=tone,ramp=ramp,h=h,lay=lay,seg=seg,occ=occ,w=w,kind=kind,edge=edge))
    def petal(s,c,a,hw,r,ri,tip=.05,lip=.10,lean=0.,t0=0.,h=.05,sq=.94,wav=.02,lipspan=(-.80,.80),lay=0.):
        """c centre, a direction (deg), hw half angle, r rim radius, ri base radius"""
        rg=s.rg;c=np.asarray(c,float);n=160;f=np.linspace(-1,1,n);ph=rg.uniform(0,6.28);R=ri+(r-ri)*np.clip(1-np.abs(f)**2.7,0,1)**.46*(1+tip*np.exp(-((f-lean)/.20)**2)+wav*np.sin(4.4*f+ph))
        d=lambda x:np.stack([np.cos(np.radians(a+x*hw)),np.sin(np.radians(a+x*hw))*sq],1)
        rim=c+d(f)*R[:,None];base=c+d(f*.72)*ri*.55;P=np.vstack([rim,base[::-1]])
        l=arc(rim);m=int(l[-1]/PIT);u=np.linspace(0,l[-1],m);ff=np.interp(u,l,f);A=c+d(ff*.60)*(ri*.55);B=np.stack([np.interp(u,l,rim[:,0]),np.interp(u,l,rim[:,1])],1);sg=rg.choice([-1,1]);bend=(.05*np.sin(ff*2.2)+.035*sg)*np.hypot(*(B-A).T)
        lx=.5*math.cos(rad(a-128));br=t0+.55*lx+rg.uniform(-.15,.15)
        s.add(P,(A,B,bend,ff),lambda u,v,br=br:br+1.75+2.0*u**1.3-.75*np.abs(v)**2.5+.45*np.sin(v*5.+ph)*(u>.3),REDS,h=h,lay=lay,seg=.27,edge=.25,kind='petal')
        if lip>0:
            k=(f>=lipspan[0])&(f<=lipspan[1]);q=resample(np.column_stack([rim[k],f[k]]),220);C=q[:,:2];g=(q[:,2]-lipspan[0])/(lipspan[1]-lipspan[0]);pk=.5+.22*sg;W=lip*np.sin(np.pi*np.clip(np.where(g<pk,g/pk*.5,.5+(g-pk)/(1-pk)*.5),0,1))**.75*(1+.12*np.sin(g*7+ph))
            N=nrm(C);N*=np.sign(np.sum(N*(C-c),1,keepdims=True)).mean();out=C+N*.012;inn=C-N*W[:,None];l=arc(C);m=int(l[-1]/PIT);u=np.linspace(0,l[-1],m);I=lambda X,sh=0.:np.stack([np.interp(np.clip(u+sh,0,l[-1]),l,X[:,i]) for i in(0,1)],1);Wm=np.interp(u,l,W);sk_=np.minimum(Wm*.75,.06)*sg
            A=np.stack([np.interp(np.clip(u-sk_,0,l[-1]),l,inn[:,i]) for i in(0,1)],1);B=np.stack([np.interp(np.clip(u+sk_,0,l[-1]),l,out[:,i]) for i in(0,1)],1);gg=np.interp(u,l,g)
            s.add(np.vstack([out,inn[::-1]]),(A,B,np.zeros(m),gg*2-1),lambda u,v,br=br:br*.9+3.45+.95*np.sin(np.pi*(v*.5+.5))**1.5+.6*np.sin(v*4+ph)+.25*u,REDS,h=.050,lay=lay+.012,seg=9.,occ=.5,kind='lip')
    def crescent(s,c,a0,a1,r0,r1,w,t0,lay,sq=.95,h=.04,ramp=REDS):
        """a petal seen on edge, wrapped round the bud: column along a spiral arc"""
        n=200;g=np.linspace(0,1,n);an=np.radians(a0+(a1-a0)*g);r=r0+(r1-r0)*g;C=np.asarray(c)+np.stack([np.cos(an)*r,np.sin(an)*r*sq],1);W=w*np.sin(np.pi*g**.8)**.7+.012;N=nrm(C);N*=np.sign(np.sum(N*(C-c),1).mean());o=C+N*W[:,None]*.5;i=C-N*W[:,None]*.5
        l=arc(C);m=int(l[-1]/PIT*1.05);u=np.linspace(0,l[-1],m);sk_=.45*np.interp(u,l,W);A=np.stack([np.interp(np.clip(u-sk_,0,l[-1]),l,i[:,k]) for k in(0,1)],1);B=np.stack([np.interp(np.clip(u+sk_,0,l[-1]),l,o[:,k]) for k in(0,1)],1);gg=np.interp(u,l,g)
        s.add(np.vstack([o,i[::-1]]),(A,B,np.zeros(m),gg*2-1),lambda u,v:t0+1.7*np.sin(np.pi*np.clip(v*.5+.5,0,1))**.8+.9*u,ramp,h=h,lay=lay,seg=9.,occ=.55,kind='wrap')
    def leaf(s,q,W,teeth=7,t0=0.,lay=0.,fold=.75,flip=1):
        """q: cubic of the midrib from the stem to the tip, W half width"""
        n=240;C=resample(bez(q,200),n);g=np.linspace(0,1,n);L=arc(C)[-1];N=nrm(C);ch=C[-1]-C[0];ch=np.array([-ch[1],ch[0]])/np.hypot(*ch);N=N*.40+ch*.60;N/=np.linalg.norm(N,axis=1,keepdims=True);T=np.stack([N[:,1],-N[:,0]],1);sh=np.sin(np.pi*np.clip(g,0,1)**.72)**.92*(1-g*.08)
        for sd in(1,-1):
            wd=W*(1. if sd==flip else fold);z=(g*teeth)%1.;saw=.86+.17*z**1.0;w=wd*sh*np.where((g>.10)&(g<.97),saw,.9);sweep=.55  # stitches lean to the tip
            w0=wd*sh*1.04;E=C+N*(sd*w)[:,None]+T*(w0*sweep)[:,None];E0=C+N*(sd*w0)[:,None]+T*(w0*sweep)[:,None];P=np.vstack([C-N*sd*.01,E0[::-1]]);m=int(max(L*1.12,arc(E0)[-1]*1.02)/PIT);le=.6*arc(E0)/arc(E0)[-1]+.4*g;k=np.interp(np.linspace(0,1,m),le,g);I=lambda X:np.stack([np.interp(k,g,X[:,i]) for i in(0,1)],1);A=I(C);B=I(E);bend=sd*-.10*np.hypot(*(B-A).T)
            lit=(sd*flip)*.55
            s.add(P,(A,B,bend,k*2-1),lambda u,v,lit=lit:t0+1.35+lit+1.35*u**1.2+.45*(v*.5+.5)-.5*np.exp(-u/.16),GRNS,h=.045,lay=lay,seg=.24,occ=1.,kind='leaf')
        g2=np.linspace(0,.94,120);V=np.stack([np.interp(g2,g,C[:,i]) for i in(0,1)],1);s.cord(V,.030*(1-.72*g2/.94),t0+3.6,lay+.02,ramp=GRNS,sl=.9)
        for j in range(1,teeth-1):  # side veins: two or three stitches each
            pass
    def cord(s,C,W,tone,lay,ramp=GRNS,sl=.5,two=0.,h=.05,kind='cord'):
        n=len(C);W=np.broadcast_to(W,(n,));N=nrm(C);o=C+N*W[:,None]*.5;i=C-N*W[:,None]*.5;l=arc(C);m=max(4,int(l[-1]/PIT));u=np.linspace(0,l[-1],m);sk_=sl*np.interp(u,l,W);A=np.stack([np.interp(np.clip(u-sk_,0,l[-1]),l,i[:,k]) for k in(0,1)],1);B=np.stack([np.interp(np.clip(u+sk_,0,l[-1]),l,o[:,k]) for k in(0,1)],1)
        s.add(np.vstack([o,i[::-1]]),(A,B,np.zeros(m),u/l[-1]*2-1),lambda u,v:tone+two*u,ramp,h=h,lay=lay,seg=9. if not two else .07,occ=.6,kind=kind)
    def stem(s,C,W,lay=0.,thorns=()):
        for x,sd in thorns:
            j=int(x*(len(C)-1));p=C[j];N=nrm(C)[j]*sd;T=C[min(j+3,len(C)-1)]-C[j-3];T/=np.linalg.norm(T)+1e-9;g=np.linspace(-1,1,6)[:,None];tip=p+N*.135-T*.045;A=p+T*g*.052+N*.01;B=np.repeat(tip[None],6,0)+T*g*.006
            s.add(np.vstack([A,tip[None]]),(A,B,np.zeros(6),g[:,0]),lambda u,v:2.2+.8*(v<0),GRNS,h=.02,lay=lay-.004,seg=9.,occ=.4,kind='thorn')
        s.cord(C,W,1.15,lay,sl=.62,two=1.9,h=.06,kind='stem')
    def bake(s,full=False):
        """clip every thread to what is seen of its shape, set its tone from the shadow of the shapes above, give it a height"""
        al=np.vstack([q['P'] for q in s.sh]);o=np.array([al[:,0].min()-.35,al[:,1].max()+.35]);W=int((al[:,0].max()+.35-o[0])*PX);H=int((o[1]-al[:,1].min()+.35)*PX);sz=(H,W);M=[poly_mask(q['P'],sz,o) for q in s.sh];top=np.zeros(sz,bool);vis=[];occ=[]
        for m in M[::-1]:
            v=m&~top;vis.append(v);occ.append(cv2.distanceTransform((~top).astype('u1'),cv2.DIST_L2,5)/PX if top.any() else np.full(sz,9.,'f4'));top|=m
        vis=vis[::-1];occ=occ[::-1];rg=s.rg;cov=[None]*len(M);ST=[];Z=[];CO=[];WW=[];UN=[];UZ=[];UC=[];UO=[];SH=[];HI=[];UH=[];cnt=0;s.o=o;s.top=top;s.hm=np.zeros(sz,'f4');sit=.10+.90*(1-np.exp(-cv2.distanceTransform(top.astype('u1'),cv2.DIST_L2,5)/PX/.085))   # the outer edge is sewn down to the cloth
        def hgt(q,m):de=cv2.distanceTransform(m.astype('u1'),cv2.DIST_L2,5)/PX;return ((q['lay']+q['h']*(1-np.exp(-de/.055)))*sit+.004).astype('f4')
        if full:
            c=np.full(sz,9.,'f4')
            for i in range(len(M)-1,-1,-1):cov[i]=c.astype('f2');c=np.where(M[i],np.minimum(c,hgt(s.sh[i],M[i])),c)
        at=lambda F,p:F[np.clip(((o[1]-p[...,1])*PX).astype(int),0,H-1),np.clip(((p[...,0]-o[0])*PX).astype(int),0,W-1)]
        for si,(q,m,v,oc) in enumerate(zip(s.sh,M,vis,occ)):
            hh=hgt(q,m);lo=np.minimum(hh,cov[si]-.030) if full else hh;mh=((cv2.dilate((m&~v).astype('u1'),np.ones((19,19)))>0)&m) if full else None;vd=cv2.dilate(v.astype('u1'),np.ones((9,9)))>0;vd&=cv2.dilate(m.astype('u1'),np.ones((3,3)))>0;s.hm=np.where(v,hh,s.hm)
            A,B,bend,vv=q['L']
            for a,b,bd,x in zip(A,B,bend,vv):
                L=math.hypot(*(b-a))
                if L<.018:continue
                n=max(6,int(L/.008));u=np.linspace(0,1,n);nn=np.array([-(b-a)[1],(b-a)[0]])/L;p=a+(b-a)*u[:,None]+nn*(bd*4*u*(1-u))[:,None];runs=[]
                for hid,mk in((0,vd),(1,mh)):
                    if mk is None:continue
                    e=np.flatnonzero(np.diff(np.concatenate([[0],at(mk,p).astype(int),[0]])));runs+=[(i0,i1-1,hid) for i0,i1 in zip(e[::2],e[1::2])]
                for i0,i1,hid in sorted(runs):
                    l=(u[i1]-u[i0])*L
                    if l<.022:continue
                    full=l<=q['seg']*1.35;cu=[i0]
                    if not full:
                        x0=i0;f=rg.uniform(.35,1.)
                        while True:
                            nx=x0+max(3,int(q['seg']*f/L*n));f=rg.uniform(.75,1.25)
                            if nx>i1-max(3,int(.06/L*n)):break
                            cu.append(nx);x0=nx
                    cu.append(i1);UN.append((*p[i0+(i1-i0)//12],*p[i1-(i1-i0)//12]));zz=at(hh,p[[i0,i1]]) if not hid else np.full(2,at(lo,p[i0:i1+1]).min());UZ.append(zz-.012);UH.append(hid);UC.append(None);UO.append(cnt)
                    jt=rg.uniform(-.28,.28)
                    for c0,c1 in zip(cu,cu[1:]):
                        mid=p[(c0+c1)//2];um=u[(c0+c1)//2];d=float(at(oc,mid));t=q['tone'](um,x)-q['occ']*(1.1 if hid else 2.0*math.exp(-d/.045)+.8*math.exp(-d/.14))+jt+rg.uniform(-.22,.22)
                        ti=int(np.clip(round(t),0,len(q['ramp'])-1));ov=0 if c1==i1 else 2;pa,pb=p[max(i0,c0-ov)],p[min(i1,c1+ov)];z=at(hh,np.stack([pa,pb])) if not hid else np.full(2,at(lo,p[max(i0,c0-ov):min(i1,c1+ov)+1]).min());HI.append(hid);ST.append((*pa,*pb));Z.append(z+rg.uniform(0,.003));CO.append(q['ramp'][ti]*rg.uniform(.93,1.07));WW.append(q['w']);SH.append(si);cnt+=1
                    tt=int(np.clip(round(q['tone'](.4,x)-1.2),0,len(q['ramp'])-1));UC[-1]=q['ramp'][tt]*.8
        if full:   # sewing order: in every ring of petals the front one first, so the work grows from the stem up; the layers stay as they are
            kd=[q['kind'] for q in s.sh];p0=kd.index('petal');od=list(range(p0));i=p0
            for m_ in(5,5,4,3):od+=[i+2*j+e for j in range(m_)[::-1] for e in(0,1)];i+=2*m_
            od+=list(range(i,len(kd)));rk=np.argsort(od);a_=np.array(SH);pm=np.argsort(rk[a_],kind='stable');inv=np.empty(len(pm),int);inv[pm]=np.arange(len(pm));ST,Z,CO,WW,HI=[np.array(q)[pm] for q in(ST,Z,CO,WW,HI)];UO=inv[np.minimum(np.array(UO),len(pm)-1)];SH=rk[a_][pm]
        r=dict(hid=np.array(HI),uh=np.array(UH),st=np.array(ST),z=np.array(Z),co=np.array(CO),w=np.array(WW),un=np.array(UN),uz=np.array(UZ),uc=np.array(UC),uo=np.array(UO),sh=np.array(SH),first=[int(np.argmax(np.array(SH)>=i)) for i in range(len(s.sh))],kinds=[q['kind'] for q in s.sh],mask=top,hm=s.hm,o=o,px=PX);return r
def head(A,c=(0,.46),R=1.10,lay=.045):
    c=np.asarray(c,float);K=R;A.rg=np.random.default_rng(A.hs)   # the same flower in every layout
    def ring(n,r,ri,hw,sh,off,t0,lip,lay,order=None,**k):
        an=[off+360/n*i for i in range(n)];an.sort(key=lambda a:-math.sin(rad(a))+.02*math.cos(rad(a)))
        for j,a in enumerate(an):
            dn=-math.sin(rad(a));A.petal(c+np.array([0,sh])*K,a+A.rg.uniform(-4,4),hw,(r*(1+.07*dn))*K,ri*K,lip=lip*K*(1+.25*dn),t0=t0,lay=lay+j*.004,lean=A.rg.uniform(-.3,.3),**k)
    ring(5,.98,.34,46,-.03,-90,-.35,.105,lay,tip=.07,h=.05)
    ring(5,.77,.26,47,.035,-54,-.15,.095,lay+.035,tip=.05,h=.05)
    ring(4,.565,.18,56,.085,-90,-.05,.085,lay+.07,tip=.04,h=.05)
    ring(3,.40,.10,74,.125,-30,.10,.070,lay+.10,tip=.02,h=.045)
    b=c+np.array([0,.145])*K
    # the heart: petals rolled round each other
    q=np.linspace(0,2*np.pi,60);A.add(b+np.stack([np.cos(q),np.sin(q)*.95],1)*.235*K,*disc(b,.235*K),REDS,h=.03,lay=lay+.13,seg=9.,kind='heart')
    for a0,da,r0,r1,w,t in((196,250,.208,.172,.070,1.7),(62,240,.150,.122,.058,2.1),(-70,235,.103,.078,.046,2.5),(150,330,.058,.020,.036,3.0)):A.crescent(b,a0,a0+da,r0*K,r1*K,w*K,t,lay+.15+(.215-r0)*.16)
def disc(b,r):
    m=int(2*r/PIT);y=np.linspace(-r,r,m);x=np.sqrt(np.maximum(r*r-y*y,0));A_=np.stack([b[0]-x,b[1]+y*.95],1);B_=np.stack([b[0]+x,b[1]+y*.95],1);return (A_,B_,np.zeros(m),y/r),lambda u,v:0.
def bud(A,c,r,a):
    """half-open bud, points along a (deg)"""
    c=np.asarray(c,float);d=np.array([math.cos(rad(a)),math.sin(rad(a))]);A.petal(c-d*r*.55,a+26,34,r*1.55,r*.2,lip=.07*r/.3,t0=-.5,lay=.03,sq=1.);A.petal(c-d*r*.55,a-26,34,r*1.55,r*.2,lip=.07*r/.3,t0=-.1,lay=.04,sq=1.);A.petal(c-d*r*.6,a,36,r*1.62,r*.2,lip=.10*r/.3,t0=.25,lay=.06,sq=1.,tip=.10)
    for q in(38,-38,0):e=np.array([math.cos(rad(a+q)),math.sin(rad(a+q))]);p=c-d*r*.72;A.leaf([p,p+e*r*.35,p+e*r*.7+d*r*.05,p+e*r*(1.0 if q else .8)+d*r*.12],.075*r/.3,teeth=2,t0=.7,lay=.09,fold=.9)
def sepal(A,c,a,l,w,lay):
    d=np.array([math.cos(rad(a)),math.sin(rad(a))]);n=np.array([-d[1],d[0]]);c=np.asarray(c);A.leaf([c,c+d*l*.4+n*w*.3,c+d*l*.75+n*w*.2,c+d*l],w,teeth=3,t0=.1,lay=lay,fold=.8)
def build(kind='std',seed=5,full=False):
    A=Art(seed)
    if kind=='std':
        C=resample(bez([(.05,-.35),(.30,-1.10),(-.42,-1.55),(.14,-2.38)]),200);P=lambda x:C[int(x*199)]
        A.stem(C,.082-.018*np.linspace(0,1,200)+.05*np.clip((np.linspace(0,1,200)-.93)/.07,0,1)**2,lay=.0,thorns=((.44,-1),(.72,1)))
        A.leaf([P(.70),P(.70)+(-.30,.02),P(.70)+(-.66,.24),P(.70)+(-1.10,.20)],.29,t0=-.1,lay=.02,flip=-1)
        A.leaf([P(.30),P(.30)+(-.20,.02),P(.30)+(-.46,.16),P(.30)+(-.86,.02)],.21,teeth=6,t0=.35,lay=.03,flip=-1)
        A.leaf([P(.58),P(.58)+(.32,.10),P(.58)+(.66,.40),P(.58)+(1.12,.46)],.30,t0=.15,lay=.02,flip=1)
        for a,l in((-152,.92),(-118,1.0),(-60,1.02),(-26,.94)):sepal(A,(.0+.55*math.cos(rad(a)),.42+.62*math.sin(rad(a))),a+(8 if a<-90 else -8),l*.62,.12,.03)
        head(A)
    if kind=='chest':   # wide spray for a big chest: leaves fan out on both sides, one bud
        C=resample(bez([(.05,-.3),(.10,-.8),(-.10,-1.10),(.28,-1.50)]),160);A.stem(C,.088+.05*np.clip((np.linspace(0,1,160)-.9)/.1,0,1)**2,lay=.0,thorns=((.72,-1),))
        for q,w,t0,te,fl in(([(-.55,.02),(-1.05,.16),(-1.45,.52),(-1.98,.46)],.27,.35,7,-1),([(-.45,-.2),(-.95,-.34),(-1.35,-.30),(-1.86,-.62)],.30,.0,8,-1),([(.02,-.84),(-.35,-.94),(-.72,-.92),(-1.12,-1.26)],.25,.2,7,-1),([(.55,.02),(1.05,.10),(1.42,.44),(1.94,.34)],.28,.2,7,1),([(.45,-.2),(.98,-.36),(1.32,-.40),(1.84,-.78)],.30,-.1,8,1),([(.03,-.90),(.42,-.92),(.72,-.96),(1.10,-1.30)],.24,.3,7,1)):A.leaf([np.array(p) for p in q],w,teeth=te,t0=t0,lay=.02,flip=fl)
        head(A)
    if kind=='climb':   # a long shoot for the front of a shirt
        C=resample(np.vstack([bez([(.05,-.3),(.30,-1.1),(.26,-1.75),(.0,-2.35)]),bez([(.0,-2.35),(-.26,-2.95),(-.34,-3.6),(-.02,-4.55)])[1:]]),300);P=lambda x:C[int(x*299)];x=np.linspace(0,1,300);A.stem(C,.092-.018*x+.05*np.clip((x-.95)/.05,0,1)**2,lay=.0,thorns=((.30,1),(.47,-1),(.66,-1),(.86,1)))
        b=bez([P(.57),P(.57)+(-.18,.06),P(.57)+(-.62,.14),P(.57)+(-.66,.62)]);A.cord(resample(b,120),.058,1.8,.0,sl=.6,h=.045);bud(A,b[-1]+np.array([-.01,.20]),.30,97)
        for u,q,w,t0,te,fl in((.20,((.16,.16),(.40,.50),(.74,.62)),.24,.25,7,1),(.34,((-.18,.10),(-.52,.36),(-.78,.70)),.24,.0,7,-1),(.47,((.20,.14),(.52,.46),(.92,.66)),.27,.1,8,1),(.70,((-.16,.08),(-.44,.36),(-.66,.72)),.23,.25,7,-1),(.79,((.20,.12),(.50,.42),(.86,.60)),.25,-.05,7,1)):A.leaf([P(u)]+[P(u)+np.array(z) for z in q],w,teeth=te,t0=t0,lay=.02,flip=fl)
        for a,l in((-150,.94),(-116,1.0),(-62,1.0),(-28,.94)):sepal(A,(.55*math.cos(rad(a)),.42+.62*math.sin(rad(a))),a+(8 if a<-90 else -8),l*.62,.12,.03)
        head(A)
    if kind=='pocket':  # grows out of a chest pocket
        C=resample(bez([(.02,-.3),(.16,-.9),(-.10,-1.4),(.04,-2.3)]),160);P=lambda x:C[int(x*159)];A.stem(C,.105,lay=.0,thorns=((.62,1),))
        A.leaf([P(.29),P(.29)+(.34,.06),P(.29)+(.74,.30),P(.29)+(1.16,.12)],.27,t0=.15,lay=.02,flip=1);A.leaf([P(.33),P(.33)+(-.34,.08),P(.33)+(-.74,.34),P(.33)+(-1.14,.16)],.27,t0=.1,lay=.02,flip=-1);head(A)
    return A.bake(full)
def mats():
    """silk thread whose shine keeps the colour of the thread"""
    import stitch;from eng import MATS
    if 'silkr' not in MATS:
        m=stitch.MATS['silk'];x='m.emit=(c*.75+.10)*uKeyCol*(sp*.34+s2*.05)';assert x in m;MATS['silkr']=m.replace(x,'m.emit=(c*1.25+.028)*uKeyCol*(sp*.40+s2*.075)')
class Rose2:
    """the same stitches as thread in the scene. put(h): h stitches are sewn, draw(E,h,amt)"""
    def __init__(s,E,r=None,kind='std'):
        from stitch import Thread;mats()
        r=r or build(kind,full=True);s.r=r;s.st=r['st'];s.co=r['co'];s.un=r['un'];s.uc=r['uc'];s.uo=r['uo'];s.a=Thread(E,len(s.st)+4,4,4);s.b=Thread(E,len(s.un)+4,2,2);s.vis=r['hid']==0;s.uv=r['uh']==0;c=(s.st[:,:2]+s.st[:,2:])/2;s.c0=gf(c,4,axis=0,mode='nearest');s.c1=gf(c,70,axis=0,mode='nearest')
        s.ma=s.pack(s.st,s.co,r['w'],r['z']);s.mb=s.pack(s.un,s.uc,np.full(len(s.un),.030),r['uz'])
    def pack(s,st,co,w,z,g=None):
        a=np.column_stack([st[:,:2],z[:,0]]);b=np.column_stack([st[:,2:],z[:,1]])
        if g is not None:b=a+(b-a)*g[:,None]
        d=b-a;l=np.linalg.norm(d,axis=1)+1e-9;t=d/l[:,None];y=np.stack([-t[:,1],t[:,0],0*l],1);y/=np.linalg.norm(y,axis=1,keepdims=True)+1e-9;n=np.cross(t,y);c=(a+b)/2;m=np.zeros((len(a),16),'f4');hz=(w*np.minimum(1.35,.8+l))[:,None]
        for i in range(3):m[:,4*i]=d[:,i];m[:,4*i+1]=y[:,i]*w;m[:,4*i+2]=(n*hz)[:,i];m[:,4*i+3]=c[:,i]
        m[:,12:15]=co;m[:,15]=l/w;return m
    def put(s,h):
        n=len(s.st);k=int(min(n,max(0,h)));m=s.ma[:k] if k<n else s.ma[s.vis]   # once all is sewn, what lies hidden is left out
        if k<n and h>k:m=np.vstack([m,s.pack(s.st[k:k+1],s.co[k:k+1],s.r['w'][k:k+1],s.r['z'][k:k+1],np.array([max(.02,h-k)]))])
        s.a.n=len(m);s.a.buf.write(m.tobytes()) if len(m) else 0;u=s.mb[s.uo<h] if k<n else s.mb[s.uv];s.b.n=len(u);s.b.buf.write(u.tobytes()) if len(u) else 0
    def draw(s,E,h,amt=1.,M=None,**k):
        if E.si==0:s.put(h)
        for t in(s.b,s.a):
            if t.n:E.draw(t.mesh,'silkr',M,inst=t.buf,ninst=t.n,uSpec=.12,uP0=(amt,0,0,0),**k)
def view(r,f,k=300,bg=(200,215,220)):
    o=r['o'];H,W=[int(x*k/r['px']) for x in r['mask'].shape];im=np.full((H*2,W*2,3),bg,'u1');s=np.where(r['co']<.0031,r['co']*12.92,1.055*r['co']**(1/2.4)-.055)
    q=lambda x,y:(int((x-o[0])*k*2),int((o[1]-y)*k*2));[cv2.line(im,q(*a[:2]),q(*a[2:]),tuple(int(255*v) for v in c[::-1]*(.86+.22*((i*7)%5)/5)),max(1,int(TW*k*1.9)),cv2.LINE_AA) for i,(a,c) in enumerate(zip(r['st'],s))];cv2.imwrite(f,cv2.resize(im,(W,H),interpolation=cv2.INTER_AREA))
if __name__=='__main__':
    import sys
    for k in sys.argv[1:] or ['std']:r=build(k);print(k,len(r['st']),len(r['un']),r['mask'].shape,r['o'],flush=True);view(r,f'../out/rv/r2d_{k}.jpg',170)
