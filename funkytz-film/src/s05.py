from tee import *
#      time  print  cloth  bg  ink  word    size(width m) y  gloss
SET=[(0.,None,(.02,.018,.017),BLACK,ORANGE,'FUNK ',0,0),
 (1.,'human',(.018,.017,.0165),CREAM,ORANGE,'HUMAN ',.385,-.30),
 (1.5,'dealer',(.60,.592,.575),TEAL,BLACK,'DEALER ',.33,-.31),
 (2.,'king',(.018,.016,.016),(.62,.010,.016),BLACK,'FOCUSED ',.37,-.31),
 (2.5,'gold',(.02,.018,.016),MAROON,GOLD,'1897 ',.35,-.31),
 (3.,'balance',(.60,.585,.555),(.03,.028,.027),CREAM,'BALANCE ',.20,-.31),
 (3.5,'cute',(.60,.585,.56),PINK,BLACK,'TOO CUTE ',.36,-.30)]
B=[s[0] for s in SET[1:]]
class Shot:
    DUR=4.;N=24;ENV='studio';SHUT=.6
    def __init__(s,E):
        s.t=garment(E,'tee-m');E.env('studio');E.weave('knit');E.tex('sdf',sdf(),mip=False,wrap=False);s.w=quad(E)
        for q in SET:
            if q[1]:printtex(E,q[1])
            word(E,q[5].strip(),q[5])
    def __call__(s,E,t):
        E.defaults();lead=.24;k=sum(t>=b-lead*.42 for b in B);T0,pn,cl_,bg,ink,wd,pw,py=SET[k];a=spin(t,B,lead);om=(spin(t+.008,B,lead)-spin(t-.008,B,lead))/.016;lag=(spin(t-.05,B,lead)-a);lag2=spin(t-.10,B,lead)-spin(t-.05,B,lead)
        lb=max([0]+[b for b in B if t>=b]);kick=math.exp(-(t-lb)*7) if lb>0 else 0
        z=expo(pr(0,.95,t)*.9)/expo(.9);yc=-.345
        e=mix(np.array([0,-.30,.105+.36]),np.array([.10*math.sin(t*1.6),-.30+.05*math.sin(t*2.3),1.37-.06*(t-1)]),z);e[2]-=.09*kick;g=mix(np.array([0,-.30,0]),np.array([0,yc,0]),z)
        E.u.update(uKeyPos=(-2.2,1.6,2.6),uKeyCol=(2.05,2.0,1.9),uAmb=.72,uSky=.6);E.keyc=(0,yc,-.1);E.keyr=1.05;E.keysize=.55;E.skyr=1.15
        E.cam(e,g,fov=37,focus=np.linalg.norm(e-g)-.1,ap=.008*z,near=.05,far=30,roll=.05*math.sin(t*1.9)*z+.05*kick*(1 if k%2 else -1))
        n,asp=word(E,wd.strip(),wd);wz=-.62;E.draw(s.w,'wall',tr(0,yc,wz)@sc(5.2,3.2,1),tex=n,uBase=tuple(np.array(bg)*.60),uInk=tuple(np.array(ink)*.60),uSpec=0.,uP0=(5.2,3.2,z if k==0 else 1.,0),uRow=(.62*(1-.04*kick),asp,.30*(t-T0)+.55*(1-expo((t-T0+.1)*3)),.5),cast=False,uAmb=.86)
        M=tr(0,yc+.02*math.sin(t*4),0)@rx(.03*math.sin(t*3))@ry(a+.12*math.sin(t*2.2)*z)@sc(1.02+.03*kick)@tr(0,-yc,0)
        cu=s.t.curve(t*1.0);u=dict(uMode=tuple(c*.7 for c in cu),uBend=(lag*.30,min(.30,abs(om)*.011),min(.35,abs(om)*.012),0),uBase=cl_,uRough=.88,uSheen=.10 if cl_[0]<.1 else .15,uWeaveS=9.,uWeaveN=.40,uSide=1. if k%2==0 else 0.)
        if k==0:u.update(uP1=(1.,1-ss(.08,.55,t),0,0),uQ=(0,-.30,.2435,0),uT=t+2.,uAmp=1.)
        else:nm,ar=printtex(E,pn);u.update(uPrint=(0,py,pw,pw*ar),uP0=(1,.6,0,0))
        E.draw(s.t,'tee',M,deform=TWIST,tex=None if k==0 else nm,texb=None,**u);return tuple(bg)
def post(a,t):return srgb(tone(bloom(a,.05,.9),.74))
