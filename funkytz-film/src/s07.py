from type3d import *
from stitch import *;import needle
from tee import printtex,TWIST
WC=(.150,.0042,.0165);GOLDT=(.86,.43,.05);IV=(.66,.585,.43)
def ease_w(u):return u*u*(3-2*u)
class Shot:
    """7: Punjab. 0-4 embroidery + phulkari, 4-8 Saragarhi"""
    DUR=8.;N=28;ENV='studio';SHUT=.5;SHJ=0.;CLEAN=0.
    def __init__(s,E):
        E.env('studio');E.env('hot');E.env('dark');E.weave('canvas')
        p=shape_path('baloo','ਪੰਜਾਬ',1000);from satin2 import satin2;s.st,s.h=satin2(p,4.4,.0185);s.un=tatami(p,4.4,.022,.55);o=np.argsort(s.un[:,0]);s.un=s.un[o]
        # underlay stitches appear just before the satin gets there
        c=(s.st[:,:2]+s.st[:,2:])/2;from scipy.spatial import cKDTree;_,i=cKDTree(c).query((s.un[:,:2]+s.un[:,2:])/2);s.uo=i
        from scipy.ndimage import gaussian_filter1d as gf;s.c0=gf(c,3,axis=0,mode='nearest');s.c1=gf(c,16,axis=0,mode='nearest');s.c2=gf(c,62,axis=0,mode='nearest');s.tw=Thread(E,len(s.st)+4);s.tu=Thread(E,len(s.un)+4,3,3)
        # phulkari field
        P=[];C=[];D=[];R=.30;pal=[ORANGE,GOLDT,(.95,.16,.36),IV,(.0,.33,.36)]
        for j in range(-9,10):
            for i in range(-16,17):
                if (i+j)%2:continue
                cx,cy=i*R,j*R*1.0;dx=max(0,abs(cx)-2.35);dy=max(0,abs(cy+.02)-1.13)
                if abs(cx)<2.52 and abs(cy+.02)<1.32:continue
                ring=math.hypot(dx,dy*1.15);m=(abs(i)//2+abs(j)//2)%5;q=(i*i+3*j*j)
                a,b=diamond(cx,cy,R*.90,.0175,pal[(abs(i)+abs(j))//2%5]);P.append(a);C.append(b);D.append(np.full(len(a),ring))
                a,b=diamond(cx,cy,R*.34,.0175,pal[((abs(i)+abs(j))//2+2)%5]);P.append(a);C.append(b);D.append(np.full(len(a),ring+.35))
        s.ph=np.vstack(P);s.pc=np.vstack(C);s.pd=np.concatenate(D);r=np.random.default_rng(2);s.pd=s.pd+r.uniform(0,.12,len(s.pd));s.tp=Thread(E,len(s.ph)+4,3,4);s.lift=np.where(np.arange(len(s.ph))<0,0,0.);print('stitches',len(s.st),len(s.un),len(s.ph))
        s.nd=needle.build(E);s.fl=Mesh(E,np.array([[-20,-13,0],[20,-13,0],[20,13,0],[-20,13,0.]])*4,np.tile([0,0,1.],(4,1)),[0,1,2,0,2,3],np.array([[-20,-13],[20,-13],[20,13],[-20,13.]])*4);s.th=Tube(E,160,10);s.sub=None
        # Saragarhi layers
        a=cv2.cvtColor(cv2.imread(T+'/p_gold.png',-1),cv2.COLOR_BGRA2RGBA);big=cv2.cvtColor(cv2.imread(T+'/p_gold2.png',-1),cv2.COLOR_BGRA2RGBA);h,w=a.shape[:2];s.pw,s.phh=w,h;rgb=a[...,:3].astype('f4')*(a[...,3:]/255.);s.L={}
        def poly(p,b=2.):m=np.zeros((h,w),'u1');cv2.fillPoly(m,[np.array(p,'i4')],255);return cv2.GaussianBlur(m,(0,0),b)/255.
        fort=poly([(120,600),(215,588),(220,520),(272,503),(280,473),(330,470),(333,448),(368,440),(465,460),(547,480),(566,495),(610,490),(645,465),(690,455),(735,473),(852,495),(856,590),(900,615),(1000,620),(1012,700),(1000,860),(90,860)]);
        row=poly([(0,840),(60,842),(108,808),(150,793),(205,828),(240,870),(480,880),(515,838),(560,828),(600,788),(680,798),(700,835),(752,832),(795,803),(840,850),(858,872),(900,868),(930,828),(1000,828),(1012,900),(1064,900),(1064,1182),(0,1182)],3.);
        front=poly([(243,712),(258,665),(290,630),(345,638),(372,690),(372,772),(400,780),(440,745),(478,690),(520,610),(588,500),(583,468),(612,468),(672,370),(684,376),(626,470),(626,492),(545,640),(520,700),(545,770),(540,850),(505,940),(500,1000),(505,1182),(185,1182),(200,1060),(228,960),(236,810),(290,775),(252,765)],2.)
        fl1=poly([(612,186),(626,195),(700,250),(960,280),(960,330),(900,430),(830,405),(690,345),(620,332)]);pole=poly([(610,190),(618,190),(624,480),(614,480)],1.);fl2=poly([(845,640),(1064,770),(1064,910),(1000,870),(900,840),(860,800)])
        txt=np.zeros((h,w),'f4');yy,xx=np.mgrid[0:h,0:w];arc=(np.hypot(xx-532,yy-(640))>.0);txt=((yy<(20+ ((xx-532)/532.)**2*215+80))).astype('f4')
        al=a[...,3]/255.;sky_=al*(1-txt)*(yy<650);hole=((cv2.dilate(np.maximum(np.maximum(fl1,pole),np.maximum(front,fort)),np.ones((9,9)))>.3)&(yy<640)).astype('u1');small=cv2.resize(rgb.astype('u1'),(w//4,h//4));hs=cv2.resize(hole,(w//4,h//4),interpolation=cv2.INTER_NEAREST);inp=cv2.resize(cv2.inpaint(small,hs,6,cv2.INPAINT_TELEA),(w,h));k=cv2.GaussianBlur(hole.astype('f4'),(0,0),2)[...,None];sk_=rgb*(1-k)+inp*k
        fr2=((cv2.dilate(front,np.ones((9,9)))>.3)).astype('u1');inp2=cv2.resize(cv2.inpaint(small,cv2.resize(fr2,(w//4,h//4),interpolation=cv2.INTER_NEAREST),6,cv2.INPAINT_TELEA),(w,h));k2=cv2.GaussianBlur(fr2.astype('f4'),(0,0),2)[...,None];mid=rgb*(1-k2)+inp2*k2
        BG=big[...,:3].astype('f4');U2=lambda m:cv2.resize(np.asarray(m,'f4'),(w*2,h*2),interpolation=cv2.INTER_CUBIC)
        def put(n,c,al_):E.tex('g_'+n,np.dstack([np.clip(c,0,255),np.clip(U2(al_) if al_.shape[0]==h else al_,0,1)*255]).astype('u1'),wrap=False)
        k3=np.clip(U2(k2[...,0] if k2.ndim==3 else k2),0,1)[...,None];rs=np.random.default_rng(5);sm=sum(cv2.resize(rs.random((n_*2,n_*2)).astype('f4'),(w*2,h*2),interpolation=cv2.INTER_CUBIC)*a_ for n_,a_ in((5,.5),(11,.27),(24,.15),(60,.08)));sm=np.clip((sm-.32)/.36,0,1)[...,None];smoke=sm*np.array([150,84,40.],'f4')+(1-sm)*np.array([34,17,12.],'f4')
        mid2=BG*(1-k3)+smoke*k3;k4=np.clip(U2(k[...,0] if k.ndim==3 else k),0,1)[...,None];sk_=BG*(1-k4)+np.dstack([U2(inp[...,i]) for i in range(3)])*k4
        hz=np.clip((yy-20)/60.,0,1);put('sky',sk_,np.maximum(sky_,hole*al*0+ (hole*(yy<620)))*1.);solid=np.clip(1-(yy-1090)/90.,0,1);sx_=np.clip(np.minimum(xx,w-1-xx)/170.,0,1);sx_=sx_*sx_*(3-2*sx_);fort=fort*sx_;row=row*np.clip(sx_*1.3,0,1)
        put('fort',mid2,fort);put('row',mid2,row*solid);put('front',BG,front*solid);put('fl1',BG,np.maximum(fl1*al,pole));put('fl2',BG,fl2*np.clip(al*1.5,0,1))
        X,Y,q=grid(70,60,1,1);s.wq=Mesh(E,np.stack([X,Y,0*X],-1).reshape(-1,3),np.tile([0,0,1.],(X.size,1)),q,np.stack([X+.5,.5-Y],-1).reshape(-1,2));s.q=quad(E)
        s.words=[text3d(E,'anton',t,1.,.16,.022,track=.02) for t in('HONOUR','NEVER','RETREATS')];s.yr=[text3d(E,'anton',t,1.,.16,.022,track=.02) for t in('18','97')]
        rng=np.random.default_rng(8);s.em=[(rng.uniform(-1,1),rng.uniform(0,1),rng.uniform(-1,1),rng.uniform(.4,1),rng.uniform(.5,1.6)) for _ in range(170)]
        s.tee=garment(E,'tee-m');printtex(E,'gold');import polish;polish.goldfix(E)
    # ----- embroidery
    def head(s,t):  # stitches completed
        n=len(s.st);return float(keys(t,[(0,0),(.95,95),(1.05,110),(2.,n)],lambda u:u)) if t<2 else n
    def emb(s,E,t):
        E.defaults();E.env('studio');E.weave('canvas');ft=E.ft;nh=s.head(t)
        if E.si==0:
            f=s.head(ft);i=np.arange(len(s.st));g=np.clip(f-i,0,1);s.tw.set(s.st,np.tile(np.array(IV),(len(s.st),1)),.0235,g,np.full(len(s.st),.012));k=s.uo<f+10;s.tu.set(s.un,np.tile(np.array(IV)*.85,(len(s.un),1)),.024,k*1.)
            r=0 if ft<1.9 else sum(.95*eo((ft-b)/.45,3) for b in(1.95,2.5,3.,3.5) if ft>=b)-.05;s.tp.set(s.ph,s.pc,.0205,np.clip((r-s.pd)/.16,0,1))
        at=lambda C,q:np.array([np.interp(q,np.arange(len(C)),C[:,0]),np.interp(q,np.arange(len(C)),C[:,1]),0.]);i=min(int(nh),len(s.st)-1);fr_=nh-int(nh) if t<2 else 1.;a,b=s.st[i,:2],s.st[i,2:]
        if i%2:a,b=b,a
        ph=t*15.;pc=mix(at(s.c0,nh),at(s.c1,nh),ss(.8,1.2,t));sw=(b-a)*(.5*math.cos(ph*math.pi));pt=pc[:2]+sw*.6;hz=abs(math.cos(ph*math.pi));tip=np.array([pt[0],pt[1],.02+.34*abs(math.sin(math.pi*ph))**.8-.10*(hz**8)])
        up=ei(pr(1.98,2.3,t),2)*6;tip[2]+=up;ey=tip+np.array([.10,.55,2.2])*1.05+np.array([.03*math.sin(t*40),0,0])
        j=min(int(nh),len(s.st)-1);foc=mix(at(s.c1,nh),at(s.c2,nh),ss(.7,1.3,t))
        # camera: macro crawl -> chase -> crane up to top view
        c1=foc+np.array([-.55+.35*t,-1.05,.62]);g1=foc+np.array([.05,.05,.05]);w=eio(pr(.92,1.35,t),2);c2=foc+np.array([-1.7,-2.0,1.75]);g2=foc+np.array([.25,.12,0]);c=mix(c1,c2,w);g=mix(g1,g2,w)
        kk=sum(math.exp(-(t-b_)*10) for b_ in(2.,2.5,3.,3.5) if t>=b_);v=eio(pr(1.75,2.25,t),2.6);H=mix(4.6,6.0,pr(2.,4.,t))-.12*kk+7.*ei(pr(3.72,4.,t),3);an=mix(-.55,.10,eio(pr(2.,3.9,t),1.3));c3=np.array([math.sin(an)*H*.34,-H*.42+.4*pr(2,4,t),H*.90]);c=mix(c,c3,v);g=mix(g,np.array([0,-.02,0]),v);d=np.linalg.norm(c-g)
        E.cam(c,g,up=(0,1,.0) if True else 0,fov=mix(34,40,v),focus=mix(np.linalg.norm(c-foc),d,v),ap=mix(.022,.02,v)*(1-.6*v),near=.05,far=60,roll=mix(-.12,.08,pr(0,1.8,t))*(1-v)+.10*math.sin(an*3)*v)
        L=an*3.5+t*1.6;E.u.update(uFog=mix(.55,.05,v),uFog0=mix(2.6,7.,v),uFogCol=tuple(np.array(WC)),uKeyPos=(foc[0]*(1-v)+5.5*math.cos(L+1.8),4.0*math.sin(L*.8+1.4)+1,3.6),uKeyCol=(2.5,2.3,2.05),uAmb=.40,uSky=.6);E.keyc=tuple(foc*(1-v));E.keyr=mix(1.5,5.2,v);E.keysize=.5;E.skyr=E.keyr
        E.draw(s.fl,'cloth2',uBase=WC,uRough=.95,uSheen=.10,uSpec=0.,uWeaveS=.62,uWeaveN=1.1)
        for th in(s.tu,s.tw,s.tp):
            if th.n:E.draw(th.mesh,'silk',inst=th.buf,ninst=th.n,uSpec=.3,uP0=(1.,0,0,0))
        if t<2.35:
            E.draw(s.nd,'steel',needle.place(tip,ey)@sc(1,2.1,2.1),uBase=(.85,.85,.87),uRough=.18,uMetal=1.,ENV='dark',uAmb=1.6)
            eh=tip+(ey-tip)*.92;last=np.array([*a,.03]);q=np.linspace(0,1,160)[:,None];sl=np.array([-.45,-.30,.55]);pts=last*(1-q)**3+3*(last+np.array([-.05,-.05,.35]))*q*(1-q)**2+3*(eh+sl)*q*q*(1-q)+eh*q**3;s.th.set(pts,.0115);E.draw(s.th,'thread',uBase=IV,uRough=.7,uSheen=.3,uP0=(3,30.,900,0))
        return WC
    # ----- battle
    def embers(s,E,t,c0,sp,bx,by,bz,amt,col=(1.,.36,.06)):
        e=E.c['eye'];f=nz(E.c['tgt']-e);r=nz(np.cross(f,(0,1,0)));u=np.cross(r,f);B=np.eye(4);B[:3,0]=r;B[:3,1]=u;B[:3,2]=-f;ap=E.c['ap'];fd=E.c['focus']
        for i,(x,y,z,b,v) in enumerate(s.em):
            q=(y+t*.22*v)%1;p=np.array([c0[0]+bx*x+.10*bx*math.sin(t*2.*v+i),c0[1]+by*(q*2-1),c0[2]+bz*z+.08*math.cos(t*2.7+i)]);d=np.dot(p-e,f)
            if d<.15:continue
            co=ap*abs(d-fd)/fd;R=max(sp*(.5+b*.7),co*.9);fl=.6+.4*math.sin(t*23+i*3);E.draw(s.q,'bok',tr(*p)@B@sc(2*R),blend=True,add=True,cast=False,uSpec=0.,uEmit=tuple(np.array(col)*b*fl*amt*min(3.,(sp/R)**1.4*3)*math.sin(q*math.pi)**.5))
    def war(s,E,t):  # t 0..2
        E.defaults();E.env('hot');k=1/532.;W,H=s.pw*k,s.phh*k;Y=lambda y:-(y-680)*k;kk=sum(math.exp(-(t-b)*9) for b in(0,.5,1.,1.5) if t>=b);fl=.92+.10*math.sin(t*31)+.06*math.sin(t*47)
        z=mix(1.42,1.02,eo(t/2,1.6))-.05*kk;x=mix(-.20,.16,eio(t/2,1.3));e=np.array([x,mix(-.24,.08,eio(t/2,1.4)),z]);sh_=.012*kk;e[:2]+=np.array([math.sin(t*93),math.cos(t*81)])*sh_;E.cam(e,(x*.25,mix(-.14,.02,t/2),-.4),fov=46,focus=mix(1.0,1.42,ss(.0,.4,t)),ap=.010,near=.05,far=30,roll=.05*math.sin(t*2.5))
        E.under=sky(E,'fire',FIRE,t,A=(kk,0,0,0));mid=(H*.5*0+Y(s.phh/2))
        def L(n,z_,s_=1.,g=1.,df='',**u):
            sc_=(1.6-z_)/1.6;E.draw(s.wq,'ink2',tr(0,Y(s.phh/2)*sc_,z_)@sc(W*sc_*s_,H*sc_*s_,1),deform=df,tex='g_'+n,blend=True,cast=False,uSpec=0.,uP1=(g,0,0,0),uTime=t,**u)
        L('sky',-1.3,1.12,1.35*fl+.35*kk);L('fl1',-.92,1.03,.95,WAVE,uBend=(.60,.38,.10,1.));wi=min(2,int(t/.5)) if t<1.62 else 3
        L('fort',-.75,1.05,.95)
        if wi<3 or t<2:
            i=min(wi,2);b=i*.5;rx_=.150 if i==2 else 0.;ry_=.075 if i==2 else 0.;u=eo((t-b+.06)/.16,3);m=s.words[i];sw=(1.72 if i!=2 else 1.40)/m.w;sq=sum(math.exp(-(t-b)*14) for b in(b,) if t>=b)
            E.draw(m,'chrome',tr(rx_,Y(585)+ry_,mix(1.1,-.42,u)-.05*(t-b))@ry(mix(.5,-.12+.16*(t-b),u)*(1 if i%2 else -1))@sc(sw*(1+.05*sq),.70*(1-.03*sq)*(1 if i!=2 else .86),sw),uBase=(1.,.56,.14),uMetal=1.,uRough=.24,uP0=(.06,0,0,0),uEmit=(.05,.016,.002),cast=False)
        L('row',-.16,1.,1.05);L('fl2',-.10,1.,1.,WAVE,uBend=(.80,.62,.08,1.));L('front',.16,1.,1.1)
        E.u.update(uKeyPos=(-1.5,2.2,2.6),uKeyCol=(4.4,2.6,1.1),uAmb=1.25);s.embers(E,t+3,(0,0,0),.0035,1.3,1.0,1.1,2.2)
        return (.010,.004,.001)
    def back(s,E,t):  # t 0..2 : it was a print all along, on a real back, in three colours, one a beat
        import ppl
        E.defaults();E.env('hot');E.weave('knit');k=min(2,int(t/.5)-1) if t>=.5 else -1;q=t-(k+1)*.5 if k>=0 else t;kk=math.exp(-q*8);d=ei(pr(1.70,2.,t),3)
        if k<0:  # the real cloth, close
            z=ss(0,.5,t);e=np.array([.05*math.sin(t*2)*z,-.305-.01*z,mix(.50,.98,z)-.05*kk+.10]);g=np.array([0,-.305-.01*z,.10]);E.cam(e,g,fov=36,focus=max(.1,np.linalg.norm(e-g)-.03),ap=.010*z,near=.02,far=30,roll=.05*math.sin(t*2.6))
            E.under=sky(E,'fire',FIRE,t+2,A=(kk*.6,1.,0,0));E.u.update(uKeyPos=(1.9,1.4,1.6),uKeyCol=(2.4,1.5,.8),uAmb=.55,uSky=.5,uRim=(2.6,1.05,.30),uRimDir=(-.6,.5,-.6));E.keyc=(0,-.34,0);E.keyr=.95;E.keysize=.4
            nm,ar=printtex(E,'gold');cu=s.tee.curve(t);E.draw(s.tee,'tee',ry(math.pi+.10*math.sin(t*2)),deform=TWIST,tex=nm,uMode=tuple(c*.8 for c in cu),uBend=(.06*math.sin(t*3),0,0,0),uBase=(.013,.0115,.011),uRough=.9,uSheen=.10,uWeaveS=9.,uWeaveN=.5,uSide=0.,uPrint=(0,-.310,.36,.36*ar),uP0=(1,.5,.55+.9*kk,0))
            s.embers(E,t+5,(0,-.35,0),.0026,.95,.75,.75,1.8*ss(0,.4,t));return (.010,.004,.001)
        f,pw,cx,cy,tone_,em,ti=(('saragarhi-1897_0',.411,-.012,-.084,0.,(1.,.36,.06),(1.06,.96,.86)),('saragarhi-1897_2',.513,.027,.006,1.,(.22,.55,1.),(.88,.96,1.12)),('saragarhi-1897_4',.406,.037,-.071,2.,(.85,.88,.95),(.96,.98,1.02)))[k]
        h=.50/pw;sd=1 if k%2 else -1;D=mix((1.50,1.40,1.46)[k],(1.40,1.33,1.40)[k],eo(q/.5,2))-.07*kk;a=sd*(.10-.34*q);e=np.array([math.sin(a)*D*.6,.02-.04*q,D]);g=np.array([0,0,0]);e=mix(e,np.array([.0,-.02,.34]),d);E.cam(e,g+np.array([0,-.02,0])*d,fov=36,focus=max(.1,e[2]-.05),ap=.008*(1-d),near=.02,far=30,roll=.05*sd*(kk-.4)+.6*d)
        E.under=sky(E,'fire3',FIRE3,t+2,A=(kk*.8,1.,tone_,0));E.u.update(uKeyPos=(-1.4,1.3,2.2),uKeyCol=(2.,2.,2.),uAmb=.8,uRim=(0,0,0))
        for n,x in enumerate(('18','97')):
            m=s.yr[n];u=eo((q+.03)/.16,3);sw=.62/m.w;E.draw(m,'chrome',tr((-1 if n==0 else 1)*(.66+(1-u)*.9+.05*q),.10,-.34)@ry((.25 if n==0 else -.25)+.12*math.sin(t*2))@sc(sw,.62,.5),uBase=((1.,.56,.14),(.30,.55,1.),(.80,.82,.86))[k],uMetal=1.,uRough=.24,uP0=(.06,0,0,0),uEmit=tuple(np.array(em)*.05),cast=False)
        ppl.put(E,f,ry(-sd*(1-eo(q/.16,3))*.9)@tr(-cx*h,-cy*h,0)@sc(h*(1+.03*kk)),wrap=em,sw=-.7+2.4*q,fl=.55*math.exp(-q*14),wr=.80,gain=.90,tint=ti,cast=False)
        s.embers(E,t+5,(0,0,.1),.0026,.95,.62,.55,1.9,em);return (.010,.004,.001)
    def __call__(s,E,t):
        if t<4:return s.emb(E,t)
        if t<6:return s.war(E,t-4)
        return s.back(E,t-6)
MATS['cloth2']=MATS['weave'].replace('*X.r','').replace('mix(1.,w.z,.85)','mix(1.,w.z,.75)')
MATS['ink2']='void mat_(inout Mat m){vec4 t=texture(uTex,U);m.a=t.a*uAlpha;m.base=vec3(0);m.ao=0.;m.sheen=0.;m.emit=t.rgb*uP1.x;}'
WAVE='void deform(inout vec3 q,inout vec3 m){float k=clamp((q.x+.5-uBend.x)/uBend.y,0.,1.);q.y+=sin(k*7.-uTime*9.)*.022*k;q.z+=sin(k*6.-uTime*9.+1.)*uBend.z*k;q.x-=.02*k*sin(uTime*5.);}'
FIRE='''vec3 sky(vec3 d,vec2 v){vec2 p=(v-.5)*vec2(1.78,1.);float r=length(p-vec2(0.,.05));vec2 q=p*2.2;float n=fbm(q+vec2(uT*.13,-uT*.35)+fbm(q*2.-vec2(0.,uT*.3))*.9);vec3 c=vec3(.9,.27,.045)*pow(n,2.6)*1.5*exp(-r*mix(1.8,3.2,uA.y))*(1.+uA.x*.6);return c*mix(1.,.42,uA.y);}'''
FIRE3='''vec3 sky(vec3 d,vec2 v){vec2 p=(v-.5)*vec2(1.78,1.);float r=length(p-vec2(0.,.05));vec2 q=p*2.2;float n=fbm(q+vec2(uT*.13,-uT*.35)+fbm(q*2.-vec2(0.,uT*.3))*.9);vec3 c=(uA.z<.5?vec3(.9,.27,.045):uA.z<1.5?vec3(.06,.28,.95):vec3(.42,.45,.52))*pow(n,2.6)*1.5*exp(-r*mix(1.8,3.2,uA.y))*(1.+uA.x*.6);return c*mix(1.,.62,uA.y);}'''
def rays(a,cx,cy,amt):
    h,w=a.shape[:2];s=cv2.resize(np.maximum(a-.55,0),(w//4,h//4),interpolation=cv2.INTER_AREA);o=s.copy();c=(cx*w/4,cy*h/4);z=1.
    for i in range(5):z=1+.035*2**i/1.6;M=np.array([[z,0,c[0]*(1-z)],[0,z,c[1]*(1-z)]]);o=.5*o+.5*cv2.warpAffine(o,M,(w//4,h//4))
    return a+cv2.resize(cv2.GaussianBlur(o,(0,0),1.5),(w,h))*amt*np.array([1.,.62,.28],'f4')
def post(a,t):
    if t<4:return srgb(tone(bloom(a,.05,.8)))
    if t<6:h,w=a.shape[:2];y=np.arange(h)[:,None,None]/h;b=rays(a,.5,.33,.62)-a;a=a*1.16+cv2.GaussianBlur(b,(0,0),w/240.)*np.clip(1.08-y*1.35,.12,1).astype('f4')
    else:a=rays(a,.5,.4,.5*ss(6.2,6.8,t))
    if t<6:x=srgb(tone(bloom(a,.09,.8)));x=x.clip(0,1);return x*.42+(x*x*(3-2*x))*.58
    return srgb(tone(bloom(a,.16,.7)))
