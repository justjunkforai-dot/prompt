from tee import *;import ppl
WHO=dict(human='human-after-all_0',dealer='dealer_0',king='king-stay-focused_0',gold='saragarhi-1897_0',balance='balance_0',cute='too-cute-panda_0')
PY=dict(human=-.055,dealer=-.05,king=-.055,gold=-.03,balance=-.045,cute=-.05)
#      time  print  cloth  bg  ink  word    size(width m) y  gloss
NM_='two tees get a full second: wide on the beat, then the lens snaps to the print'
SET=[(0.,None,(.02,.018,.017),BLACK,ORANGE,'FUNK ',0,0),
 (1.,'human',(.018,.017,.0165),CREAM,ORANGE,'HUMAN ',.335,-.305),
 (2.,'dealer',(.55,.54,.52),TEAL,BLACK,'DEALER ',.300,-.300),
 (2.5,'king',(.018,.016,.016),(.62,.010,.016),BLACK,'FOCUSED ',.325,-.305),
 (3.,'cute',(.55,.535,.515),PINK,BLACK,'TOO CUTE ',.305,-.290)]
B=[s[0] for s in SET[1:]]
SNAP=[(1.5,1.80,-.092,.86),(3.5,9.,-.150,.80)]   # time, back again, print centre, distance
class Shot:
    DUR=4.;N=24;ENV='studio';SHUT=.6;SHJ=.012;CLEAN=1.;CUTS=[b-.24*.42 for b in (1.,2.,2.5,3.)]
    def n(s,t):return 46 if any(-.15<t-b<.06 for b in B) or any(-.02<t-b[0]<.12 for b in SNAP) else 24
    def __init__(s,E):
        s.t=garment(E,'tee-m');E.env('studio');E.weave('knit');E.tex('sdf',sdf(),mip=False,wrap=False);s.w=quad(E)
        for q in SET:
            if q[1]:printtex(E,q[1])
            word(E,q[5].strip(),q[5])
        import polish;polish.goldfix(E)
    def __call__(s,E,t):
        E.defaults();lead=.24;k=sum(t>=b-lead*.42 for b in B);T0,pn,cl_,bg,ink,wd,pw,py=SET[k];a=spin(t,B,lead);om=(spin(t+.008,B,lead)-spin(t-.008,B,lead))/.016;lag=(spin(t-.05,B,lead)-a);lag2=spin(t-.10,B,lead)-spin(t-.05,B,lead)
        lb=max([0]+[b for b in B if t>=b]);kick=math.exp(-(t-lb)*7) if lb>0 else 0
        z=expo(pr(0,.95,t)*.9)/expo(.9);yc=-.372
        e=mix(np.array([0,-.30,.095+.36]),np.array([.10*math.sin(t*1.6),-.315+.05*math.sin(t*2.3),1.50-.05*(t-1)]),z);e[2]-=.09*kick;g=mix(np.array([0,-.30,0]),np.array([0,yc,0]),z);sp=0.;sk_=0.
        for t0,t1,dy,ds in SNAP:
            v=eo(pr(t0-.03,t0+.11,t),3)*(1-eio(pr(t1-.06,t1+.10,t),2.));q_=max(0,t-t0);sk_+=math.exp(-q_*13)*(t>=t0-.01);sp+=v;c_=np.array([0,yc+dy,.03]);e=mix(e,c_+np.array([.10*math.sin(t*1.6)-.05,.05,ds-.16*q_]),v);g=mix(g,c_,v)
        E.u.update(uKeyPos=(-2.7,1.75,2.1),uKeyCol=(2.15,2.1,2.0),uAmb=.64 if cl_[0]<.1 else .76,uSky=.65,uRim=(.62,.62,.68) if cl_[0]<.1 else (.10,.10,.11),uRimDir=(.55,.35,-.75));E.keyc=(0,yc,-.1);E.keyr=1.05;E.keysize=.28;E.skyr=1.15
        E.cam(e,g,fov=37,focus=np.linalg.norm(e-g)-.1,ap=.008*z,near=.05,far=30,roll=.05*math.sin(t*1.9)*z+.05*kick*(1 if k%2 else -1)+.055*sk_-.03*sp)
        n,asp=word(E,wd.strip(),wd);wz=-.62;E.draw(s.w,'wall',tr(0,yc,wz)@sc(5.2,3.2,1),tex=n,uBase=tuple(np.array(bg)*.66),uInk=tuple(np.array(ink)*.66),uSpec=0.,uP0=(5.2,3.2,z if k==0 else 1.,0),uRow=(.62*(1-.04*kick),asp,.30*(t-T0)+.55*(1-expo((t-T0+.1)*3)),.5),cast=False,uAmb=.86,uSky=.12,uRim=(0,0,0))
        rem=a-round(a/math.pi)*math.pi
        if k>0 and abs(rem)<.80:
            q=t-B[k-1];fl=math.exp(-max(0,q)*13)*(q>-.03);ppl.put(E,WHO[pn],tr(0,yc+PY[pn]+.004*math.sin(t*4),.02)@ry(rem*.62+.10*math.sin(q*3.2-.5))@sc(1.13*(1+.04*fl)),wrap=bg,sw=-.8+3.*max(0,q),fl=.40*fl+.16*sk_,wr=.30);return tuple(bg)
        M=tr(0,yc+.02*math.sin(t*4),0)@rx(.03*math.sin(t*3))@ry(a+.12*math.sin(t*2.2)*z)@sc(1.06+.03*kick)@tr(0,-yc,0)
        cu=s.t.curve(t*1.0);u=dict(uMode=tuple(c*.7 for c in cu),uBend=(lag*.30,min(.30,abs(om)*.011),min(.35,abs(om)*.012),0),uBase=cl_,uRough=.88,uSheen=.10 if cl_[0]<.1 else .15,uWeaveS=9.,uWeaveN=.40,uSide=1. if k%2==0 else 0.)
        if k==0:u.update(uP1=(1.,1-ss(.08,.55,t),0,0),uQ=(0,-.30,.2435,0),uT=t+2.,uAmp=1.)
        else:nm,ar=printtex(E,pn);u.update(uPrint=(0,min(py,(-.118 if k%2==0 else -.075)-pw*ar/2),pw,pw*ar),uP0=(1,.6,0,0))
        E.draw(s.t,'tee',M,deform=TWIST,tex=None if k==0 else nm,texb=None,**u);return tuple(bg)
def post(a,t):return srgb(tone(bloom(a,.05,.9),.74))
