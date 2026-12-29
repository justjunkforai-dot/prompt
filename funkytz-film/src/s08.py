from type3d import *
from tee import printtex,TWIST
import needle
class Sew(Mesh):
    """flat panels -> finished tee, 23 key poses"""
    def __init__(s,E):
        r,P=fzload('sew');px=r['px'];s.K=[(P[f'p{i}'].reshape(-1,4)[:,:3]*px,P[f'n{i}'].reshape(-1,4)[:,:3]/127.) for i in range(23)];k=(P['n0'].reshape(-1,4)[:,2]<0).astype(float)
        Mesh.__init__(s,E,s.K[0][0],s.K[0][1],P['index'],P['uv'].reshape(-1,2)*px,P['ext'].reshape(-1,4)/255.,k,dyn=True)
    def pose(s,f,split=0.):
        f=cl(f,0,22);i=min(21,int(f));u=f-i;p=s.K[i][0]*(1-u)+s.K[i+1][0]*u;n=s.K[i][1]*(1-u)+s.K[i+1][1]*u;n=n/(np.linalg.norm(n,axis=1,keepdims=True)+1e-9)
        if split:p=p+np.outer(1-2*s.stat[4][:,0],[0,0,split])
        s.update(p,n)
#    time word bg text side
BEAT=[(0.,'240',MAROON,CREAM),(.5,'GSM',ORANGE,BLACK),(1.,'HEAVY',(.030,.028,.027),CREAM),(1.5,'WEIGHT',TEAL,CREAM),(2.,'S',GOLD,BLACK),(2.25,'M',MAROON,PINK),(2.5,'L',PINK,MAROON),(2.75,'XL',TEAL,BLACK),(3.,'CUT',ORANGE,CREAM),(187/60,'SEW',(.030,.028,.027),ORANGE),(3.25,'PRINT',PINK,MAROON),(202/60,'WEAR',CREAM,ORANGE)]
PR=[None]*10+['dealer',None]
def dragonprint(E):
    f=T+'/p_dragon.png'
    from s06 import hands
    if not os.path.exists(f):
        h=hands(E);k=1500;W=int(k*.80);im=np.zeros((k,W,4),'f4')
        for n in h:
            t,(tx,ty,w,hh)=h[n];q=cv2.resize(t.astype('f4'),(int(w*k*.93),int(hh*k*.93)),interpolation=cv2.INTER_AREA);C=(int(.46*W),int(.40*k));o=(-14,-10) if n=='claw' else (14,10);x0=int(C[0]+o[0]-tx*k*.93);y0=int(C[1]+o[1]-ty*k*.93);ys,xs=max(0,-y0),max(0,-x0);q=q[ys:,xs:];y0,x0=max(0,y0),max(0,x0);hq=min(q.shape[0],k-y0);wq=min(q.shape[1],W-x0);q=q[:hq,:wq];a=q[...,3:]/255.;d=im[y0:y0+hq,x0:x0+wq];d[...,:3]=d[...,:3]*(1-a)+q[...,:3]*a;d[...,3:]=np.maximum(d[...,3:],q[...,3:])
        cv2.imwrite(f,cv2.cvtColor(im.astype('u1'),cv2.COLOR_RGBA2BGRA))
class Shot:
    DUR=4.;N=24;ENV='studio';SHUT=.36;SHJ=.012;CLEAN=1.;CUTS=[.5,1.,1.5,2.,2.25,2.5,2.75,3.,187/60,3.25,202/60,3.5]
    def n(s,t):  # more passes while something slams in
        return 42 if any(0<=t-b<.085 for b in(2.,2.25,2.5,2.75,3.,187/60,3.25,202/60)) or t<.12 else 24
    def __init__(s,E):
        E.env('studio');E.env('dark');E.weave('knit');s.sew=Sew(E);s.tee=garment(E,'tee-m');X,Y,q=grid(60,60,1,1,True);z=(Y+.5)*0;s.W={}
        for _,w,_,_ in BEAT:s.W[w]=text3d(E,'dela' if w not in('240',) else 'dela',w,1.,.22,.016,track=-.01)
        # seamless sweep backdrop
        u=np.linspace(0,1,60);prof=[]
        for v in u:
            if v<.4:prof.append((-1.02,2.2-v/.4*4.4))
            elif v<.7:a=(v-.4)/.3*math.pi/2;prof.append((-1.02+.9*(1-math.cos(a)),-2.2-.9*math.sin(a)))
            else:prof.append((-.12+(v-.7)/.3*4.,-3.1))
        prof=np.array(prof);x=np.linspace(-16,16,3);P=np.array([[xx,y,zz] for y,zz in prof for xx in x]);g=np.gradient(prof,axis=0);n=np.stack([0*g[:,0],-g[:,1],g[:,0]],1);n/=np.linalg.norm(n,axis=1,keepdims=True);n=np.repeat(n,3,0);i=np.arange(180).reshape(60,3);ix=np.stack([i[:-1,:-1],i[:-1,1:],i[1:,1:],i[:-1,:-1],i[1:,1:],i[1:,:-1]],-1).reshape(-1);s.bg=Mesh(E,P,n,ix,P[:,:2]*1.)
        s.th=Tube(E,420,10);import build_sizes;s.sz=build_sizes.Sizes(E);dragonprint(E)
        for k in PR:
            if k:printtex(E,k)
    def __call__(s,E,t):
        E.defaults()
        if 2.<=t<3.-1e-4:E.weave('knit');return s.sz(E,t)
        if t>=3.5-1e-4:return s.sz.dark(E,t-3.5)
        k=max(0,sum(t>=b[0]-1e-4 for b in BEAT)-1);tb,wd,bg,fc=BEAT[k];q=t-tb;kick=math.exp(-q*10);yc=-.33;dead=t>=3.5
        gap=(BEAT[k+1][0] if k+1<len(BEAT) else 3.5)-tb;a=.42*math.sin(t*1.15-1.2)+(0 if t<2 else .16*math.sin(k*2.4))
        R=1.85-.10*kick-.16*pr(0,3.4,t);e=np.array([math.sin(a)*R,yc+.10+.22*math.sin(t*1.9),math.cos(a)*R]);g=np.array([0,yc+.01,-.05]);ro=.07*math.sin(t*2.3)+.03*kick*(1 if k%2 else -1)
        if dead:
            u=t-3.5;e=np.array([.16-.3*u,yc+.42+.35*u,1.15-.55*u]);g=np.array([0,yc+.26,0]);ro=.05
        E.cam(e,g,fov=39,focus=np.linalg.norm(e-g)-.12,ap=.012,near=.05,far=40,roll=ro)
        if dead:E.env('dark');E.u.update(uKeyPos=(-1.6,2.6,-1.6),uKeyCol=(3.2,3.1,3.),uAmb=.55,uSky=.2,uRim=(.55,.55,.6),uRimDir=(0,.6,-.8))
        else:E.env('studio');E.u.update(uKeyPos=(-2.8,2.7,2.3),uKeyCol=(2.05,2.0,1.92),uAmb=.70,uSky=.75)
        E.keyc=(0,-.45,-.4);E.keyr=1.75;E.keysize=.36;E.skyr=1.9
        if not dead:
            E.draw(s.bg,'plain',uBase=tuple(np.array(bg)*.69),uRough=.95,uSpec=0.,cast=False)
            m=s.W[wd];big=3<k<8;u=eo((q+.03)/.10,3);sq=.22*math.exp(-q*13)*math.cos(q*42)
            if big:wi=1.05 if wd!='XL' else 1.30;h=1.18;Mt=tr(.50+(1-u)*2.5,-1.02+h*(1-sq)/2,-.75)
            else:wi={3:.92,4:1.06,5:1.14,6:1.24}[len(wd)];lo=t>=3.-1e-6;h=.18 if lo else .215;wi*=.90 if lo else 1.;Mt=tr(0,-0.672+(.058 if lo else 0.)+h*(1-sq)/2-(1-u)*.8,.50)
            E.draw(m,'paint',tr(0,0,0)@ry(a*(.62 if not big else .3))@Mt@sc(wi/m.w*(1+sq*.3),h*(1-sq),.9 if big else .40),uBase=tuple(np.array(fc)*.72),uP0=tuple(np.array(fc)*.38)+(0,),uRough=.6,uSpec=.6)
        if wd=='WEAR':
            from ppl import put;E.u.update(uRim=(0,0,0));put(E,'dealer_0',ry(a)@tr(0,yc+.075+.02*kick,.0)@ry(.5*math.exp(-q*30))@sc(1.36*(1+.04*kick)),wrap=bg,sw=-.4,fl=.4*math.exp(-q*30),wr=.25);return tuple(np.array(bg)*.9)
        # garment
        f=keys(t,[(0,0),(.36,0.),(.5,3.,lambda u:u*u),(.85,6),(1.,10,lambda u:u*u),(1.35,13),(1.5,17,lambda u:u*u),(1.95,22)])
        cloth=(.55,.535,.505) if t<1. else (.018,.017,.0165) if not(t>=3.125 and t<3.25) else (.135,.006,.016)
        if wd in('HEAVY','WEIGHT'):cloth=(.55,.535,.505)
        if t>=3.:cloth=(.55,.535,.512)
        if PR[k] in('dealer','cute','dragon'):cloth=(.55,.535,.512)
        ff=ss(.36,.52,t)*(1-ss(1.05,1.45,t));spin_=a*mix(.35,.9,ff)+.5*math.sin(t*2.+.4)*(t<2)*(1-.93*ff)+ (2*math.pi*eo(pr(0,.5,t),2.5) if t<.5 else 0);S_=dict(S=.72,M=.86,L=1.,XL=1.16).get(wd,1.)
        if k>=4 and k<8:pv=[.6,.72,.86,1.][k-4];S_=mix(pv,S_,spring(q,3.2,11))
        S_=float(S_)*(1+.03*kick);M=tr(-.40 if 3<k<8 and not dead else 0,yc+.03*math.sin(t*3.)*(not dead)+(.165 if not(3<k<8) and not dead else 0),.05)@rz(.05*math.sin(t*2.6))@ry(spin_)@sc(S_)@tr(0,-yc,0)
        base=dict(uRim=E.u['uRim'] if dead else (.62,.62,.68) if cloth[2]<.1 else (.10,.10,.11),uRimDir=E.u['uRimDir'] if dead else (.55,.35,-.75),uBase=cloth,uRough=.88,uSheen=.14,uWeaveS=9.,uWeaveN=.45)
        if t<2. or wd in('CUT','SEW'):
            if t>=3.:
                if E.si==0:s.sew.pose(1.+q*8 if wd=='CUT' else 9.+q*40,.16 if wd=='CUT' else 0.)
            elif E.si%4==0:s.sew.pose(keys(E.ft+ (E.si/max(1,s.N)-.5)*.018,[(0,0),(.36,0.),(.5,3.,lambda u:u*u),(.85,6),(1.,10,lambda u:u*u),(1.35,13),(1.5,17,lambda u:u*u),(1.95,22)]),.42*(1-eo(pr(.0,.5,t),2)))
            E.draw(s.sew,'tee',M,uP0=(0,0,0,0),**base)
            # one orange thread whips round the panels and pulls them shut
            u=np.linspace(0,1,420);g_=pr(0,1.9,t) if t<3 else .55;tw=u*2*math.pi*7+t*9.;r=mix(.95,.30,eo(g_,2))*(1+.12*np.sin(u*40+t*13))+.55*np.clip(u-.86,0,1)*7;y=-.70+.78*u+.02*np.sin(u*60-t*20);p=np.stack([np.cos(tw)*r*1.15,y,np.sin(tw)*r*.72],-1);s.th.set(p,.0042);E.draw(s.th,'thread',tr(0,.13,.05),uBase=ORANGE,uRough=.7,uSheen=.5,uP0=(3,60.,1500,0),cast=t<.5)
        else:
            n=PR[k];cu=s.tee.curve(t*1.3);u=dict(base,uMode=tuple(c*.7 for c in cu),uBend=(.25*math.exp(-q*8)*(1 if k%2 else -1),0,0,0),uSide=1.)
            if n:nm,ar=printtex(E,n);pw={'human':.32,'dealer':.300,'king':.315,'cute':.305,'dragon':.345}[n];u.update(uPrint=(0,min(-.30,-.118-pw*ar/2),pw,pw*ar),uP0=(1,.6,0,0))
            else:nm=None
            E.draw(s.tee,'tee',M,deform=TWIST,tex=nm,**u)
        return tuple(np.array(bg)*.9) if not dead else (.002,.002,.0025)
def post(a,t):return srgb(tone(bloom(a,.05,.9),.76))
