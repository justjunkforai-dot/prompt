from type3d import *
from tee import printtex,TWIST
from s08 import Sew,dragonprint
WH=(.54,.526,.50);BK=(.018,.017,.0165)
#      name  cloth  width y
CAT=[('human',BK,.335,-.305),('cute',WH,.305,-.29),('gold',BK,.315,-.305),('dealer',WH,.30,-.30),('king',BK,.32,-.305),('dragon',WH,.345,-.30),('blue',BK,.315,-.305),('balance',WH,.19,-.31),('panda',WH,.29,-.30),('stripe',WH,0,0)]
WD=[('EVERY',0.,.5),('THING',.5,1.),('ON THE',1.,1.5),('RAIL',1.5,2.),('15',2.,2.5),('DESIGNS',2.5,3.)]
COLS=[((.022,.020,.019),CREAM),(ORANGE,BLACK),(TEAL,CREAM),(MAROON,GOLD)]
def hanger(E):
    a=np.linspace(0,1,14);hook=[(.028*math.sin(q),.115+.028*math.cos(q)+.0,0) for q in np.linspace(-2.2,math.pi,16)];p=hook+[(0,.06,0),(0,.045,0),(.02,.035,0),(.16,-.022,0),(.19,-.036,0),(.185,-.050,0),(0,-.050,0),(-.185,-.050,0),(-.19,-.036,0),(-.16,-.022,0),(-.02,.035,0),(0,.045,0)]
    P,N,U=tube(p,.0042,7);return Mesh(E,P,N,tubeidx(len(p),7),U)
class Shot:
    DUR=8.;N=22;ENV='studio';SHUT=.36;SHJ=0.;CLEAN=0.;CUTS=[.5,1.,1.5,2.,2.25,2.5,2.75,3.,4.]
    DZ=.36;NT=6;R=1.33;NEAR=float(os.environ.get('NEARD','4.8'))
    def __init__(s,E):
        E.env('studio');E.env('dark');E.weave('knit');s.lod=Sew(E);s.lod.pose(22);s.tee=garment(E,'tee-m');s.hg=hanger(E);dragonprint(E)
        for c in CAT:
            if c[2]:printtex(E,c[0])
        import polish;polish.goldfix(E)
        from s04 import sdf;E.tex('sdf',sdf(),mip=False,wrap=False)
        s.tx={w:text3d(E,'dela',w,1.,.30,.02) for w,_,_ in WD};s.rail=Tube(E,900,9);s.card=quad(E)
        import ppl,cust_person as cust;s.look=ppl.Look(E);s.cust=cust;cust.cloth(E);E.env('studio')
        s.ps=sk.Surf(900,1080);s.pn=sk.Surf(1000,1200);s.logo=None;s.pk=None
        cs=sk.Surf(256,256);c=cs.c;c.clear(0);p=skia.Path();[p.lineTo(*q) if i else p.moveTo(*q) for i,q in enumerate([(40,20),(40,206),(86,164),(118,236),(152,221),(121,151),(184,151)])];p.close();c.drawPath(p,sk.P((1,1,1),1,stroke=22));c.drawPath(p,sk.P(BLACK));E.tex('cur',sk.straight(cs.np()),wrap=False)
    # ---------- the endless rail
    def trav(s,t):
        """distance along the rail in turns; eases onto every beat"""
        b=t/.5;i=math.floor(b);f=b-i
        if t>=3.:return 6+ (t-3.)*2+5.5*(t-3.)**2.2*1.0
        return i+eio(f,2.1)
    def railshot(s,E,t):
        E.defaults();Tz=s.DZ*s.NT;tv=s.trav(t);dv=(s.trav(t+.01)-s.trav(t-.01))/.02;k=int(min(3,t//.5//1)) if False else (0 if t<1 else 1 if t<2 else 2 if t<3 else 3);bg,fc=COLS[k];kick=math.exp(-(t%.5)*9);z0=2.55-tv*Tz;ro=tv*.55+.12*math.sin(t*2)
        e=np.array([.16*math.sin(t*2.3),.12*math.cos(t*1.9),z0]);E.cam(e,(.05*math.sin(t*1.7),.04*math.cos(t*2.2),z0-3.),fov=57+min(26,2.2*max(0,dv-2.6))-3*kick,focus=2.35,ap=.022,near=.06,far=60,roll=ro)
        E.u.update(uKeyPos=(e[0]-2.4,2.6,z0+2.2),uKeyCol=(1.9,1.86,1.8),uAmb=.72,uSky=.55,uFog=.16,uFog0=2.9,uFogCol=tuple(np.array(bg)*(1. if k else 1.)));E.keyc=(0,0,z0-3.2);E.keyr=2.7;E.keysize=.6;E.skyr=2.7
        if E.si==0:
            i0=-z0/Tz;th=np.linspace(i0-1.2,i0+7.5,900)*2*math.pi;s.rail.set(np.stack([np.sin(th)*s.R,np.cos(th)*s.R,-th/(2*math.pi)*Tz],-1),.013)
        E.draw(s.rail,'chrome',uBase=(.9,.9,.92),uMetal=1.,uRough=.2,uP0=(.02,0,0,0),ENV='studio')
        first=int(math.floor(-z0/s.DZ))-1;order=[]
        for j in range(first,first+30):
            z=-j*s.DZ;d=z0-z
            if d<-.25:continue
            a=j/s.NT*2*math.pi;nm,cl_,pw,py=CAT[j%len(CAT)] if j%3!=2 else CAT[(j*7+3)%len(CAT)]
            sw=.30*math.sin((t%.5)*13+j)*math.exp(-(t%.5)*4.5)*min(1,dv+.6)+.05*math.sin(t*3+j*2);tilt=-.10-.30*min(1.,max(0,dv-2)*.08)
            M=np.linalg.multi_dot([rz(-a),tr(0,s.R-.105,z),rz(sw),rx(tilt)]);near=d<s.NEAR;m=s.tee if near else s.lod;u=dict(uBase=cl_,uRough=.88,uSheen=.12,uWeaveS=9.,uWeaveN=.4,uSide=1.,uRim=(.55,.55,.6) if cl_ is BK else (.08,.08,.09),uRimDir=(.5,.5,-.7))
            if near:cu=s.tee.curve(t+j*.7);u['uMode']=tuple(c*.8 for c in cu)
            if pw:tn,ar=printtex(E,nm);u.update(uPrint=(0,min(py,-.118-pw*ar/2),pw,pw*ar),uP0=(1,.6,0,0))
            else:tn=None;u.update(uP1=(1.,.0,0,0),uQ=(0,-.30,.2435,0),uT=t*1.3+j,uAmp=1.)
            E.draw(m,'tee',M@tr(0,-.045,0),deform=TWIST,tex=tn,**u)
            if d<5:E.draw(s.hg,'chrome',M,uBase=(.9,.9,.92),uMetal=1.,uRough=.2,uP0=(0,0,0,0),cast=False)
        for w,a,b in WD:
            if a-.07<t<b+.03:
                q=t-a;u=eo((q+.07)/.17,3);o=ei(pr(b-.13,b+.03,t),2);m=s.tx[w];wi=.98 if len(w)>2 else .62;zz=z0-1.62-mix(7.,0,u)+o*1.7;E.draw(m,'paint',tr(e[0]*.6,e[1]*.6,zz)@rz(-ro+.10*(1-u))@sc(.72*wi/m.w*(1+.10*math.exp(-max(0,q)*12)),(.185 if len(w)>2 else .33),.25),uBase=tuple(np.array(fc)*.72),uP0=tuple(np.array(fc)*.36)+(0,),uRough=.5,cast=False,uFog=0.)
        return bg
    # ---------- make it yours
    NAME='YOUR NAME'
    ST=[(0.,CREAM,WH,BLACK,0),(2.,ORANGE,BK,CREAM,1),(2.5,TEAL,(.006,.135,.160),CREAM,2),(3.,MAROON,(.16,.006,.018),GOLD,3)]
    SW=[('White',CREAM),('Black',BLACK),('Teal',TEAL),('Maroon',MAROON)]
    def state(s,t):
        n=int(cl((t-.05)/.105,0,9));k=sum(t>=a[0] for a in s.ST)-1;num='07' if t>=1.5 else f'{int(hash1(int(t*30)))*0+int(hash1(int(t*30))*100):02d}' if t>1.02 else '';sz=1 if t<3.12 else 2 if t<3.25 else 3;return s.NAME[:n],num,k,sz,t>=3.5
    def panel(s,t):
        nm,num,k,sz,cart=s.state(t);c=s.ps.c;W,H=900,1080;c.clear(0);ink=sk.P(BLACK);R=skia.Rect.MakeXYWH;c.drawRect(R(0,0,W,H),sk.P(CREAM))
        def T_(x,y,z,txt,f='archivo',p=ink,**kw):c.drawPath(sk.text_path(f,txt,z,x,y,align='l',**({'wdth':112,'wght':700}|kw if f.startswith('archivo') and f!='archivoblack' else {})),p)
        T_(44,96,60,'Make it yours','dela');d=sk.P(BLACK,1,stroke=8);d.setPathEffect(skia.DashPathEffect.Make([26,14],-t*60));c.drawLine(0,134,W,134,d)
        T_(44,206,28,'Name');c.drawRect(R(44,226,540,92),sk.P(BLACK,1,stroke=4));T_(66,290,48,nm,'archivo',wght=800)
        if t<1.3 and int(t*8)%2==0:w=sum(sk.font('archivo',48,wdth=112,wght=800).getWidths(sk.font('archivo',48,wdth=112,wght=800).textToGlyphs(nm))) if nm else 0;c.drawRect(R(72+w,246,5,52),sk.P(ORANGE))
        T_(616,206,28,'Number');c.drawRect(R(616,226,240,92),sk.P(BLACK,1,stroke=4));T_(640,296,58,num,'dela')
        T_(44,394,28,'Colour')
        for i,(n,cc) in enumerate(s.SW):
            x=44+i*207;on=i==k;c.drawRect(R(x,416,190,96),ink if on else sk.P(BLACK,1,stroke=4));c.drawRect(R(x+18,440,48,48),sk.P(cc));c.drawRect(R(x+18,440,48,48),sk.P(CREAM if on else BLACK,1,stroke=3));T_(x+80,474,25,n,p=sk.P(CREAM) if on else ink)
        T_(44,590,28,'Size')
        for i,n in enumerate(['S','M','L','XL']):
            x=44+i*130;on=i==sz;c.drawRect(R(x,612,112,96),sk.P(ORANGE) if on else sk.P(BLACK,1,stroke=4));f=sk.font('dela',40);w=sum(f.getWidths(f.textToGlyphs(n)));T_(x+56-w/2,676,40,n,'dela')
        T_(616,590,28,'Quantity');c.drawRect(R(616,612,240,96),sk.P(BLACK,1,stroke=4));T_(640,674,40,'–   1   +')
        c.drawLine(0,790,W,790,sk.P(BLACK,.35,stroke=2));b=8 if cart and t<3.62 else 0;c.drawRect(R(44+b,836+b,812-2*b,176-2*b),sk.P(ORANGE if cart else BLACK));d=sk.P(BLACK if cart else ORANGE,1,stroke=5);d.setPathEffect(skia.DashPathEffect.Make([18,12],0));c.drawRect(R(60+b,852+b,780-2*b,144-2*b),d);T_(118,950,72,'Added to cart' if cart else 'Add to cart','dela',p=sk.P(BLACK if cart else CREAM))
    def tprint(s,E,t):
        nm,num,k,_,_=s.state(t);key=(nm,num)
        if key==s.pk:return
        s.pk=key;c=s.pn.c;c.clear(0);ic=sk.P((1,1,1))
        if nm:
            p=sk.text_path('archivo',nm,150,0,0,wdth=112,wght=900);b=p.computeTightBounds();f=sk.text_path('archivo',s.NAME,150,0,0,wdth=112,wght=900,align='c').computeTightBounds();m=skia.Matrix();z=940/f.width();m.setScale(z,z*1.05);p.offset(-b.left()+f.left()+0,0);p.transform(m);p.offset(500,210);c.drawPath(p,ic)
        if num:p=sk.text_path('anton',num,100,0,0,track=2);b=p.computeTightBounds();m=skia.Matrix();m.setRectToRect(b,skia.Rect.MakeXYWH(140,300,720,840),skia.Matrix.kFill_ScaleToFit);p.transform(m);c.drawPath(p,ic)
        E.tex('namep',sk.straight(s.pn.np()),wrap=False)
    PM=(.50,-.335,.10)
    def pt(s,x,y):  # panel px -> panel local
        return np.array([(x/900-.5)*.60,(.5-y/1080)*.72,.012])
    def yours(s,E,t):
        E.defaults();nm,num,k,sz,cart=s.state(t);tb,bg,cl_,ink,_=s.ST[k];q=t-tb;pv=s.ST[max(0,k-1)];kb=[1.5,2.,2.5,3.,3.5];kick=sum(math.exp(-(t-b)*10) for b in kb if t>=b);kk=math.exp(-((t-.05)%.105)*30)*(t<1.0)
        # out of the cream tee the crowd shot dived into, back to him and the order card
        a=.16*math.sin(min(t,4.6)*.9-1.);R=1.62-.05*kick-.05*pr(0,3.5,t);z=eo(t/.46,3.);X0,Y0=-.33,-.36;e=np.array([math.sin(a)*R,-.32+.05*math.sin(t*1.1),math.cos(a)*R]);g=np.array([.10,-.355,0]);h0=np.array([X0-.03,Y0-.06,0]);e=mix(h0+np.array([0,0,.40]),e,z);g=mix(h0,g,z);E.cam(e,g,fov=37,focus=max(.1,np.linalg.norm(e-g)-.05),ap=.006*z,near=.05,far=30,roll=(.03*math.sin(t*1.4)+.012*kick)*z-.10*(1-z))
        PMm=tr(*s.PM)@ry(-.30+.04*math.sin(t*1.5))@tr(0,0,0)
        if E.si==0 or getattr(s,'_pf',None)!=E.ft:s._pf=E.ft;s.panel(max(0.,E.ft-4.));E.tex('panel',s.ps.np().copy(),wrap=False);s.tprint(E,max(0.,E.ft-4.))  # also when the shutter opens before the cut
        # colour floods out of the pressed swatch
        cx=(PMm@np.array([*s.pt(44+k*207+95,464),1]))[:3];wv=(cx[0],cx[1],2.6*eo(q/.30,1.5) if k else 99.,math.exp(-q*5) if k else 0.);E.u.update(uKeyPos=(-2.7,2.0,2.3),uKeyCol=(2.0,1.95,1.87),uAmb=.66,uSky=.65,uRim=(0,0,0));E.keyc=(0,-.35,-.1);E.keyr=1.15;E.keysize=.26;E.skyr=1.2
        E.draw(s.card,'floodw',tr(0,-.33,-.55)@sc(9,5,1),uBase=tuple(np.array(bg)*.67),uP1=tuple(np.array(pv[1])*.67)+(0,),uWv=wv,uSpec=0.,uSky=0.,uAmb=1.02,uKeyCol=(1.24,1.21,1.16),cast=False)
        hit=lambda b,d=9.,f=17.:math.exp(-(t-b)*d)*math.sin((t-b)*f) if t>b else 0.
        yaw=.11*math.sin(t*1.7+.4)-.34*math.sin(math.pi*pr(1.16,1.5,t))**2+.30*hit(1.5)+sum(sg*.34*hit(b) for b,sg in((2.,-1),(2.5,1),(3.,-1)));big=[1,1,1.03,1.06][sz]*(1+.022*kick+.004*kk+.05*(hit(3.125,12,24)+hit(3.25,12,24)))
        M=tr(X0,Y0+.010*math.sin(t*3)-.018*sum(abs(hit(b,8,14)) for b in(1.5,2.,2.5,3.)),0)@rz(.018*math.sin(t*2.1))@ry(yaw)@tr(0,-.09,0)@sc(1.17*big)@tr(0,.09/1.17,0)
        fl=math.exp(-(t-1.5)*8) if t>1.5 else 0;s.cust.draw(E,M,tuple(pv[2])+(1. if k>1 else 0.,),tuple(cl_)+(1. if k else 0.,),pv[3],ink,wv,wrap=(bg if k<3 else (1.,.42,.16)),sw=-.7+.35*t,fl=.16*kick,wr=(.26,.42,.40,.46)[k],pop=.10*fl+.03*hit(3.5),flash=.5*fl)
        pop=1-.045*(math.exp(-(t-3.5)*9) if t>=3.5 else 0);E.draw(s.card,'plain',PMm@tr(.012,-.014,-.03)@sc(.60*pop,.72*pop,1),uBase=tuple(np.array(BLACK)*1.),uSpec=0.);E.draw(s.card,'panelm',PMm@sc(.60*pop,.72*pop,1),tex='panel',uSpec=0.)
        # cursor
        P0=[(0,300,330),(1.,300,330),(1.42,740,296),(1.6,740,296),(1.93,44+207+110,470),(2.1,44+207+110,470),(2.43,44+414+110,470),(2.6,44+414+110,470),(2.93,44+621+110,470),(3.02,44+621+110,470),(3.12,44+260+60,664),(3.17,44+260+60,664),(3.24,44+390+60,664),(3.29,44+390+60,664),(3.47,560,930),(9,600,960)]
        p=keys(t,[(a_,(x,y)) for a_,x,y in P0],lambda u:eio(u,2.6));cl2=[1.5,2.,2.5,3.,3.125,3.25,3.5];pr_=sum(max(0,1-abs(t-c-.02)/.09) for c in cl2);L=s.pt(*p);z=.055-.040*min(1,pr_);sc_=.105*(1-.14*min(1,pr_))
        if t>1.0:
            for c in cl2:
                if 0<=t-c<.4:w=(t-c)/.4;pc=keys(c,[(a_,(x,y)) for a_,x,y in P0],lambda u:eio(u,2.6));E.draw(s.card,'ring',PMm@tr(*(s.pt(*pc)+[0,0,.006]))@sc(.05+.30*eo(w,3)),blend=True,cast=False,uSpec=0.,uP0=(1-w,0,0,0),uEmit=tuple(np.array(ORANGE)*1.) if k!=1 else tuple(np.array(BLACK)))
        E.draw(s.card,'ink3',PMm@tr(L[0]+.034*sc_/.105,L[1]-.044*sc_/.105,z)@sc(sc_),blend=True,cast=False,tex='cur',uSpec=0.)
        return tuple(np.array(bg))
    def __call__(s,E,t):s.CLEAN=1.;s.SHJ=.014;return s.look(E,t) if t<4. else s.yours(E,t-4.)
MATS['flood']='void mat_(inout Mat m){float d=length((P.xy-uP0.xy)*vec2(1.,1.))+.05*vn(P.xy*6.);float k=smoothstep(uP0.z+.006,uP0.z-.006,d);m.base=mix(uP1.rgb,uBase,k);m.sheen=0.;}'
MATS['panelm']='void mat_(inout Mat m){vec4 t=texture(uTex,U);m.base=t.rgb*.62;m.sheen=0.;m.rough=.8;}'
MATS['ring']='void mat_(inout Mat m){float d=length(U-.5)*2.;float w=.05+.22*uP0.x;float a=smoothstep(1.,.97,d)*smoothstep(1.-w-.03,1.-w,d)*uP0.x;m.base=vec3(0);m.ao=0.;m.a=a;m.emit=uEmit;}'
MATS['ink3']='void mat_(inout Mat m){vec4 t=texture(uTex,U);m.a=t.a*uAlpha;m.base=vec3(0);m.ao=0.;m.sheen=0.;m.emit=t.rgb*.95+.002;}'
def post(a,t):return srgb(tone(bloom(a,.05,.9),.76))
