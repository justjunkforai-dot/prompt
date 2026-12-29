"""the WhatsApp beat: a chat bubble sewn as a patch, shirt buttons as the typing dots, the number stitched in, ticks that turn blue"""
from stitch import *;import sk,skia,needle;from neat import neat,ab,bar
T0=5.25;X=6.;BC=np.array([0,-2.80]);BW,BH=6.3,1.46;PXU=330;NUM='+91 62849 61679';GR=(.0035,.105,.030);GC=(.020,.46,.12);ZB=.088
# the call to act: a second, smaller message (cream felt, tail on the other side) that answers when the ticks turn blue
CTA='SEND US YOUR DESIGN';T2=8.5;B2=np.array([1.02,-4.03]);BW2,BH2=5.30,.70;INK=(.0045,.115,.036)
CALL='M20.01 15.38c-1.23 0-2.42-.2-3.53-.56-.35-.12-.74-.03-1.01.24l-1.57 1.97c-2.83-1.35-5.48-3.9-6.89-6.83l1.95-1.66c.27-.28.35-.67.24-1.02-.37-1.11-.56-2.3-.56-3.53 0-.54-.45-.99-.99-.99H4.19C3.65 3 3 3.24 3 3.99 3 13.28 10.73 21 20.01 21c.71 0 .99-.63.99-1.18v-3.45c0-.54-.45-.99-.99-.99z'
def svg(d):
    import re;p=skia.Path();tk=re.findall(r'[a-zA-Z]|-?(?:\d+\.\d+|\.\d+|\d+)',d);i=0;x=y=0.;c='M';n={'M':2,'m':2,'c':6,'l':2,'H':1,'v':1,'h':1,'V':1,'C':6,'z':0}
    while i<len(tk):
        if tk[i].isalpha():c=tk[i];i+=1
        if c=='z':p.close();continue
        a=[float(v) for v in tk[i:i+n[c]]];i+=n[c]
        if c=='M':x,y=a;p.moveTo(x,y)
        elif c=='C':p.cubicTo(*a);x,y=a[4:]
        elif c=='c':p.cubicTo(x+a[0],y+a[1],x+a[2],y+a[3],x+a[4],y+a[5]);x+=a[4];y+=a[5]
        elif c=='l':x+=a[0];y+=a[1];p.lineTo(x,y)
        elif c in'Hh':x=a[0] if c=='H' else x+a[0];p.lineTo(x,y)
        elif c in'Vv':y=a[0] if c=='V' else y+a[0];p.lineTo(x,y)
    return p
def rm(t):return t if t<T0 else T0 if t<T0+X else t-X
def shape2(g=0.,k=PXU,ox=0.,oy=0.):
    w,h=BW2/2+g,BH2/2+g;r=.30+g;p=skia.Path();p.addRoundRect(skia.Rect.MakeLTRB(-w,-h,w,h),r,r);q=skia.Path();q.moveTo(w-.02,h-.40);q.lineTo(w+.20+g*.3,h+.09+g*.5);q.quadTo(w-.25,h+.07+g,w-.55,h-.03);q.close();p=skia.Op(p,q,skia.PathOp.kUnion_PathOp);m=skia.Matrix();m.setScale(k,k);m.postTranslate(ox,oy);p.transform(m);return p
def shape(g=0.,k=PXU,ox=0.,oy=0.):
    """bubble outline, grown by g, y down, centred at ox,oy"""
    w,h=BW/2+g,BH/2+g;r=.44+g;p=skia.Path();p.addRoundRect(skia.Rect.MakeLTRB(-w,-h,w,h),r,r);q=skia.Path();q.moveTo(-w+.02,h-.62);q.lineTo(-w-.16-g*.3,h+.30+g*.5);q.quadTo(-w+.42,h+.20+g,-w+.86,h-.04);q.close();p=skia.Op(p,q,skia.PathOp.kUnion_PathOp);m=skia.Matrix();m.setScale(k,k);m.postTranslate(ox,oy);p.transform(m);return p
class WA:
    def __init__(s,E):
        rng=np.random.default_rng(8);W,H=int(7.0*PXU),int(2.5*PXU);s.tw,s.thh=W/PXU,H/PXU;sf=sk.Surf(W,H);c=sf.c;c.clear(0);p=shape(0,PXU,W/2,H/2);R=skia.Paint.kRound_Join
        def st(col,w,a=1):q=sk.P(col,a,stroke=w);q.setStrokeJoin(R);return q
        c.drawPath(p,st((.93,.88,.76),62));c.drawPath(p,sk.P(tuple(srgb(np.array(GR)))));m=sf.np()[...,3]>200;ys,xs=np.where(m);gs=np.array(srgb(np.array(GR)))
        a=sf.np()[...,1].astype(int)-sf.np()[...,0].astype(int)
        for k in rng.integers(0,len(ys),26000):
            y,x=ys[k],xs[k];inn=a[y,x]>25;b=gs if inn else np.array((.93,.88,.76));an=rng.uniform(0,6.28);l=rng.uniform(5,13);c.drawLine(float(x),float(y),float(x+l*np.cos(an)),float(y+l*np.sin(an)),sk.P(tuple(np.clip(b*rng.uniform(.78,1.24),0,1)),.35,stroke=1.4))
        c.drawPath(p,st(tuple(gs*.45),30));it=skia.PathMeasure(p,False);L=it.getLength();d=0.
        while d<L:   # satin edge
            o,t=it.getPosTan(d);t=np.array([t.x(),t.y()]);n=np.array([-t[1],t[0]]);o=np.array([o.x(),o.y()]);c.drawLine(*(o-n*14+t*3).tolist(),*(o+n*14-t*3).tolist(),sk.P(tuple(np.clip(np.array((.10,.62,.29))*rng.uniform(.80,1.16),0,1)),1,stroke=3.4));d+=3.1
        E.tex('bub',sk.straight(sf.np()),wrap=False)
        # cord: from the cut end, down, once around the bubble
        it=skia.PathMeasure(shape(.10),False);L=it.getLength();o=np.array([[(q:=it.getPosTan(L*i/600)[0]).x()/PXU+BC[0],-q.y()/PXU+BC[1]] for i in range(601)])[:-1];i0=int(np.argmin(np.hypot(o[:,0]-(BC[0]+BW/2-.25),o[:,1]-(BC[1]+BH/2+.1))));o=np.roll(o,-i0,0)
        if o[12,0]>o[0,0]:o=np.concatenate([o[:1],o[:0:-1]])
        s.out=np.concatenate([o,o[:1]])
        f=T+'/wa4.npz'
        if os.path.exists(f):z=np.load(f);s.nu,s.hd,s.ic,s.tk,s.ub,s.ct,s.cu=[z[k] for k in 'abcdegh']
        else:
            s.nu,_=neat(ab(NUM,500,10),4.55,.0112);s.hd,_=neat(ab('WHATSAPP US',300,26),2.62,.0102);s.ct,_=neat(ab(CTA,300,16),4.62,.0104);s.cu=tatami(ab(CTA,300,16),4.62,.0135,.5)
            s.ic=tatami(svg(CALL),.52,.0105,.35)
            t=skia.Path()
            for x in(0,34):t.moveTo(x,30);t.lineTo(x+20,50);t.lineTo(x+62,4)
            q=skia.Paint(Style=skia.Paint.kStroke_Style,StrokeWidth=12,StrokeCap=skia.Paint.kRound_Cap,StrokeJoin=R);z=skia.Path();q.getFillPath(t,z);s.tk=tatami(skia.Simplify(z) or z,.44,.0095,.35);s.ub=tatami(ab(NUM,500,10),4.55,.0125,.5);np.savez(f,a=s.nu,b=s.hd,c=s.ic,d=s.tk,e=s.ub,g=s.ct,h=s.cu)
        s.X0=.50;s.nu=s.nu+np.array([s.X0,-.03]*2)+np.tile(BC,2);s.ub=s.ub+np.array([s.X0,-.03]*2)+np.tile(BC,2);h=s.hd;s.hd=h+np.array([-1.77-h[:,[0,2]].min(),.455]*2)+np.tile(BC,2);s.ic=s.ic+np.array([-2.38,0]*2)+np.tile(BC,2);s.tk=s.tk+np.array([2.52,-.46]*2)+np.tile(BC,2)
        px_=s.nu[:,[0,2]].min();fn=sk.font('archivoblack',500);w=np.array(fn.getWidths(fn.textToGlyphs(NUM)))+10;e=np.concatenate([[0],np.cumsum(w)]);x0,x1=s.nu[:,[0,2]].min(),s.nu[:,[0,2]].max();k_=(x1-x0)/(e[-1]-50);ed=x0+(e-25)*k_
        def when(a):cx=(a[:,0]+a[:,2])/2;gi=np.clip(np.searchsorted(ed,cx)-1,0,len(NUM)-1);return cx,ts[gi]+np.clip((cx-ed[gi])/(ed[gi+1]-ed[gi]),0,1)*.075
        ts=np.array([7.,7.03,7.06,9,7.25,7.29,7.33,7.37,7.41,9,7.5,7.54,7.58,7.62,7.66]);cx,s.t0=when(s.nu);_,s.tb=when(s.ub);k=np.argsort(s.t0);s.pt=s.t0[k];s.px=np.maximum.accumulate(cx[k])
        # reply bubble: felt, satin edge, running stitch that is still being finished during the hold
        W2,H2=int(5.9*PXU),int(1.35*PXU);s.tw2,s.th2=W2/PXU,H2/PXU;sf=sk.Surf(W2,H2);c=sf.c;c.clear(0);p=shape2(0,PXU,W2/2,H2/2);cr=np.array((.90,.85,.73));c.drawPath(p,st((.030,.34,.11),27));c.drawPath(p,sk.P(tuple(cr)));m=sf.np()[...,3]>200;ys,xs=np.where(m)
        for k in rng.integers(0,len(ys),15000):an=rng.uniform(0,6.28);l=rng.uniform(5,13);y,x=ys[k],xs[k];c.drawLine(float(x),float(y),float(x+l*np.cos(an)),float(y+l*np.sin(an)),sk.P(tuple(np.clip(cr*rng.uniform(.80,1.12),0,1)),.30,stroke=1.4))
        it=skia.PathMeasure(p,False);L=it.getLength();d=0.
        while d<L:
            o,t=it.getPosTan(d);t=np.array([t.x(),t.y()]);n=np.array([-t[1],t[0]]);o=np.array([o.x(),o.y()]);c.drawLine(*(o-n*11+t*2).tolist(),*(o+n*11-t*2).tolist(),sk.P(tuple(np.clip(np.array((.035,.40,.13))*rng.uniform(.78,1.18),0,1)),1,stroke=3.2));d+=3.0
        E.tex('bub2',sk.straight(sf.np()),wrap=False)
        it=skia.PathMeasure(shape2(-.095),False);L=it.getLength();n=int(L/PXU/.118);q=[it.getPosTan(L*((i+.5)/n)%L) for i in range(n)];o=np.array([[a.x()/PXU,-a.y()/PXU] for a,b in q]);t=np.array([[b.x(),-b.y()] for a,b in q]);i0=int(np.argmin(np.hypot(o[:,0]+BW2/2-.4,o[:,1]-BH2/2+.1)));o,t=np.roll(o,-i0,0),np.roll(t,-i0,0);s.run=np.concatenate([o-t*.037,o+t*.037],1)+np.tile(B2,2)
        s.ct=s.ct+np.tile(B2,2);s.cu=s.cu+np.tile(B2,2)
        for k,a in(('A',s.nu),('B',s.hd),('C',s.ic),('D',s.tk),('F',s.ub),('G',s.ct),('H',s.cu),('R',s.run)):setattr(s,k,Thread(E,len(a)+4,5,5))
        a=np.linspace(0,2*np.pi,65);s.ring=Tube(E,65,8);s.ring.set(np.stack([-2.38+.43*np.cos(a),0*a,.0*a],1)*0+np.stack([BC[0]-2.38+.44*np.cos(a),BC[1]+.44*np.sin(a),0*a+ZB+.012],1),.030)
        s.cord=Tube(E,460,10);s.card=quad(E)
        # a real shirt button: turned rim, dished face
        pr_=np.array([(0,.030),(.55,.030),(.66,.045),(.78,.085),(.88,.098),(.96,.085),(1.,.045),(.97,-.02),(.80,-.05),(0,-.05)]);m=48;th=np.linspace(0,2*np.pi,m+1);P=np.stack([pr_[:,0:1]*np.cos(th),pr_[:,0:1]*np.sin(th),np.repeat(pr_[:,1:],m+1,1)*1.6],-1);d=np.gradient(pr_*np.array([1,1.6]),axis=0);nr=np.stack([-d[:,1],d[:,0]],1);nr=nr/np.linalg.norm(nr,axis=1,keepdims=True);nr=-nr*np.sign((nr[0,1] or 1));nr=-nr if nr[0,1]<0 else nr
        N=np.stack([nr[:,0:1]*np.cos(th),nr[:,0:1]*np.sin(th),np.repeat(nr[:,1:],m+1,1)],-1);i=np.arange(len(pr_)*(m+1)).reshape(len(pr_),m+1);idx=np.stack([i[:-1,:-1],i[1:,:-1],i[1:,1:],i[:-1,:-1],i[1:,1:],i[:-1,1:]],-1).reshape(-1);s.btn=Mesh(E,P.reshape(-1,3),N.reshape(-1,3),idx,P[...,:2].reshape(-1,2))
    # needle buzzing like a phone on silent
    def buzz(s,t):return sum(ss(a,a+.03,t)*(1-ss(b-.04,b,t)) for a,b in((5.27,5.40),(5.45,5.60)))
    def hgt(s,X_,Y_,t):
        b=s.buzz(t);H=0*X_
        if b>0:r=np.hypot((X_-1.43)*.6,Y_+1.74);H=H+.030*b*np.sin(r*9-t*75)*np.exp(-r*1.1)
        for h,x,y,a in((6.,BC[0],BC[1],.085),(8.25,1.43,-1.74,.012),(T2,B2[0],B2[1],.045)):
            d=t-h
            if 0<d<1.4:r=np.hypot(X_-x,Y_-y);H=H+a*math.exp(-d*3.4)*np.sin(r*6.5-d*34)*np.exp(-((r-d*4.8)/(.45+d*1.5))**2)
        return H
    def sway(s,t,w):
        """the loose thread moves in a small draught: w runs 0..1 from the last letter to the bubble"""
        e=ss(5.9,6.6,t)*(1-ss(12.3,12.7,t));v=np.sin(np.pi*np.asarray(w))**1.5*e;return np.stack([.035*v*np.sin(t*1.9+w*3.),.018*v*np.sin(t*1.5+w*4.+1.),.035*v*(1+np.sin(t*1.9+w*3.+.6))],1)
    def cam(s,c,g,t):
        """c,g is the old lock-up; go down to the bubble, then settle on a wider lock-up that holds everything"""
        if t<5.45:return c,g
        k1=eio(pr(5.50,6.02,t),2.3);k2=eio(pr(7.80,8.70,t),2.2);q=max(0,t-6.);sw=.5*math.sin((t-5.5)*.9);D=6.50-.07*min(q,1.9)-.26*math.exp(-q*8)*(q>0);g1=np.array([.03*sw,.13-D*.3346,0]);c1=g1+nz(np.array([.10*sw,-.015,1.]))*D   # square to the cloth: the whole address, the needle and the bubble share the frame
        w=c-g;g2=np.array([.12,-1.765,0]);L_=np.linalg.norm(w);br=ss(8.4,9.6,t)*(1-ss(11.3,12.5,t));A_=.115*math.sin((t-8.3)*.80)*br;w=w+np.array([0,.55*math.sin((t-8.4)*1.05)*br,0]);w=w/L_;w=np.array([w[0]*math.cos(A_)+w[2]*math.sin(A_),w[1],w[2]*math.cos(A_)-w[0]*math.sin(A_)]);c2=g2+w*(L_*1.785*(1-.045*(1-(1-pr(8.1,12.2,t))**1.5)));g_=mix(mix(g,g1,k1),g2,k2);c_=mix(mix(c,c1,k1),c2,k2);b=s.buzz(t);kk=math.exp(-q*7) if q>0 else 0;return c_+np.array([math.sin(t*88),math.cos(t*79),0])*(.022*kk+.006*b),g_
    def pose(s,ctr,dr,t):
        """needle: buzzes, leaps, sews the digits, comes home. rest pose in, (tip,eye) out"""
        b=s.buzz(t);ctr=ctr+np.array([.012*math.sin(t*151),.026*math.sin(t*173),.02*abs(math.sin(t*120))])*b;dr=nz(dr+np.array([0,.045*math.sin(t*163),0])*b);tp=ctr-dr*.95
        if not 6.62<t<8.25:return tp,ctr+dr*.95
        x=float(np.interp(t,s.pt+.03,s.px));ph=(t-7.)*22;st=np.array([x,BC[1]-.03+.13*math.cos(ph*math.pi),ZB+.42*abs(math.sin(ph*math.pi))**.8]);sd=nz(np.array([.62,.62,.60]))
        a=eio(pr(6.62,7.0,t),2)-eio(pr(7.78,8.25,t),2.);up=1.5*math.sin(math.pi*pr(6.62,7.,t))+1.7*math.sin(math.pi*pr(7.78,8.25,t));d=nz(mix(dr,sd,a)+np.array([0,.0,.25])*math.sin(math.pi*a));tp=mix(tp,st,a)+np.array([0,0,up]);return tp,tp+d*1.9
    def draw(s,E,t,end3,cam):
        # cord
        if t>5.52:
            p=eio(pr(5.52,5.90,t),1.6);a=end3;o=s.out;l1=np.concatenate([s.link[:-1],np.full((len(s.link)-1,1),.03)],1);l1=l1+s.sway(t,.5+.5*np.linspace(0,1,len(l1)))
            P=np.concatenate([l1,np.concatenate([o,np.full((len(o),1),.03)],1)]);d=np.concatenate([[0],np.cumsum(np.linalg.norm(np.diff(P,axis=0),axis=1))]);L=d[-1];h=max(p*L,.02);q=np.linspace(0,h,460);Q=np.stack([np.interp(q,d,P[:,i]) for i in range(3)],1);v=(q-h);lf=np.exp(v*1.5)*(1-p**6);Q[:,2]+=.85*lf;Q[:,0]+=.16*lf*np.sin(q*9-t*40);Q[:,1]+=.16*lf*np.cos(q*9-t*40);s.cord.set(Q,.030);E.draw(s.cord,'thread',uBase=GC,uRough=.7,uSheen=.4,uP0=(3,11.,340.,0))
        if t>5.87:
            u=pr(5.87,6.,t);z=mix(3.6,.02,ei(u,2.4));q=t-6.;sq=.06*math.exp(-q*9)*math.cos(q*38) if q>0 else 0;M=tr(*BC,z)@rz(mix(-.35,0,eo(u,2)))@rx(mix(.75,0,u))
            for i in range(7):E.draw(s.card,'patch',M@tr(0,0,.010*i)@sc(s.tw*(1+sq),s.thh*(1+sq),1),tex='bub',cut=.5,uP0=(1. if i==6 else 0.,0,0,0),uP1=(mix(-.5,1.9,pr(8.45,9.2,t) if t<9.6 else pr(10.15,10.95,t)),.7 if 8.45<t<9.2 or 10.15<t<10.95 else 0.,0,0),uSpec=.5,uRough=.6,cast=i in(0,6))
        x_,a_=bar(t);SK=dict(uSpec=.3,uP0=(1.,0,0,0),uTime=t,uP1=(x_,a_,2.6,ss(8.8,9.4,t)))
        if t>T2-.15:   # the reply drops in on the chime
            u=pr(T2-.15,T2,t);z=mix(2.4,.014,ei(u,2.2));q=t-T2;sq=.07*math.exp(-q*9)*math.cos(q*36) if q>0 else 0;M=tr(*B2,z)@rz(mix(.30,0,eo(u,2)))@rx(mix(.6,0,u))
            for i in range(5):E.draw(s.card,'patch',M@tr(0,0,.011*i)@sc(s.tw2*(1+sq),s.th2*(1+sq),1),tex='bub2',cut=.5,uP0=(1. if i==4 else 0.,0,1.,0),uP1=((x_+2.8+.45*2.6-B2[0])/s.tw2 if 0 else -9.,0.,0,0),uSpec=.4,uRough=.7,cast=i in(0,4))
        if t>=T2:
            if E.si==0:
                r=E.ft;zz=.014+.044+.012;S2=lambda T_,st,g,col,w,dz=0.:T_.set(st,np.tile(np.asarray(col,'f8'),(len(st),1)),w,np.clip(g,0,1),np.full(len(st),zz+dz));n=len(s.ct);o=np.argsort(np.argsort(s.ct[:,0]));S2(s.G,s.ct,(pr(T2+.03,T2+.46,r)*n*1.08-o)/6,INK,.0155);o=(s.cu[:,0]-s.cu[:,0].min())/np.ptp(s.cu[:,0]);S2(s.H,s.cu,(pr(T2+.03,T2+.46,r)*1.02-o)/.02,np.array(INK)*.8,.0150,-.005);n=len(s.run);S2(s.R,s.run,(pr(T2+.5,12.0,r)*n*1.02-np.arange(n))/1.4,(.045,.42,.14),.0190)
            for T_ in(s.H,s.G,s.R):
                if T_.n:E.draw(T_.mesh,'silk2',inst=T_.buf,ninst=T_.n,**SK)
        if t>=6.:
            if E.si==0:
                r=E.ft;wh=np.array((.80,.75,.64))
                def S_(T_,st,g,col,w):T_.set(st,np.tile(np.asarray(col,'f8'),(len(st),1)) if np.ndim(col)==1 else col,w,np.clip(g,0,1),np.full(len(st),ZB))
                n=len(s.ic);S_(s.C,s.ic,(pr(6.02,6.30,r)*n*1.1-np.arange(n))/6,wh,.0165);n=len(s.hd);o=np.argsort(np.argsort(s.hd[:,0]));S_(s.B,s.hd,(pr(6.15,6.60,r)*n*1.1-o)/6,(.60,.88,.58),.0150);S_(s.A,s.nu,(r-s.t0)/.045,wh,.0165);s.F.set(s.ub,np.tile(wh*.86,(len(s.ub),1)),.0170,np.clip((r-s.tb)/.03,0,1),np.full(len(s.ub),ZB-.006))
                n=len(s.tk);x=(s.tk[:,0]+s.tk[:,2])/2;f=(x-x.min())/(np.ptp(x)+1e-9);b=np.clip((r-8.5-f*.10)/.06,0,1)[:,None];S_(s.D,s.tk,(r-8.-f*.16)/.04,np.array((.34,.46,.36))*(1-b)+np.array((.045,.42,.95))*b,.0135)
            for T_ in(s.F,s.A,s.B,s.C,s.D):
                if T_.n:E.draw(T_.mesh,'silk2',inst=T_.buf,ninst=T_.n,**SK)
            k=eo(pr(6.,6.22,t),2);E.draw(s.ring,'thread',tr(BC[0]-2.38,BC[1],0)@sc(k+.001)@tr(-(BC[0]-2.38),-BC[1],0),uBase=tuple(np.array((.80,.75,.64))),uRough=.7,uSheen=.3,uP0=(3,11.,340.,0))
        if 5.95<t<7.35:
            for i in range(3):
                a=6.03+.07*i;l=a+.20;x=s.X0+.32+(i-1)*.74;by=BC[1]-.17;fl=0.
                if t<a:continue
                if t<l:z=2.6*(1-pr(a,l,t)**2);fl=(1-pr(a,l,t))*3.
                else:
                    p=(t-l)/.25;j=p%1.;am=.52*(1 if p>=0 else 0);z=4*am*j*(1-j);fl=2*math.pi*ss(.12,.88,j)
                o=pr(6.76+.03*i,6.97+.02*i,t);e=np.array([x,by,ZB+.05+z])
                if o>0:e=mix(e,cam+np.array([(i-1)*1.9+.25,-1.15-.25*(i==1),-.2]),ei(o,1.6));fl+=o*7
                if o<1:E.draw(s.btn,'btn',tr(*e)@rx(-fl)@rz(.4+i+o*4)@sc(.25),uBase=(.80,.74,.62),uRough=.24,uSpec=.9,uSheen=0.,uEmit=(.05,.045,.036))
MATS['btn']='''void mat_(inout Mat m){vec2 q=abs(U)-vec2(.20);float h=length(q);if(h<.105)discard;m.ao=mix(.35,1.,smoothstep(.105,.19,h));float r=length(U);float s=fbm(U*vec2(1.4,5.)+3.);m.base*=mix(vec3(1.04,.98,.92),vec3(.86,.90,1.02),smoothstep(.3,.7,s))*(.92+.1*sin(r*60.)*.3);}'''
