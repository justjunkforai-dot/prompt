from eng import *;import moderngl
from fix36_f import open_f,open_u
LET=fzload('letters')[0]['letters'];HIT=[0,.25,.5,.75,1.,1.25,1.5]
MATS['letter']='''void mat_(inout Mat m){vec4 w=texture(uWeave,U*uWeaveS);m.ao=X.r*mix(1.,w.z,.4);float face=X.b;vec3 c=mix(uP1.rgb,uBase,smoothstep(.45,.55,face));float d=X.g;float st=smoothstep(.10,.13,d)*smoothstep(.22,.19,d)*face;float dash=smoothstep(.2,.3,abs(fract((U.x*1.3+U.y)*26.)-.5));
c=mix(c,uP0.rgb,st*dash*uP0.w);m.base=c*mix(.8,1.1,w.z);m.n=bump(m.n,P,U,normalize(vec3((w.xy*2.-1.)*uWeaveN+vec2(0.,st*dash*.0),1.)));m.base*=mix(.75,1.,smoothstep(.0,.08,d)+1.-face);}'''
def letters(E):
    r,P=fzload('letters');px=r['px'];p=P['pos'].reshape(-1,4)[:,:3]*px;nk=P['nrm'].reshape(-1,4);uv=P['uv'].reshape(-1,2)*px;e=P['ext'].reshape(-1,4)/255.;k=nk[:,3];ix=P['index'].reshape(-1,3).astype(int);o=[]
    for i in range(7):
        t=ix[k[ix[:,0]]==i];u,inv=np.unique(t.reshape(-1),return_inverse=True);q,n,x=p[u],nk[u,:3]/127.,e[u]
        if i<2:q,n,x=(open_f,open_u)[i](q,n,uv[u],x,inv)
        o.append(Mesh(E,q,n,inv,uv[u],x,k[u]))
    return o
WORLD=[(ORANGE,CREAM,(.02,.30,.34),BLACK),(TEAL,CREAM,(.75,.09,.01),BLACK),(MAROON,GOLD,(.10,.004,.02),CREAM),(CREAM,ORANGE,(.02,.015,.012),BLACK)]
class Shot:
    DUR=4.;N=26;ENV='studio';SHUT=.27;CUTS=[1.75,2.5,3.,3.5]
    def __init__(s,E):
        s.L=letters(E);E.env('studio');E.weave('knit');s.nx,s.ny=300,150;X,Y,s.q=grid(s.nx,s.ny,2,2,True);s.X=np.sign(X)*np.abs(X)**1.85*17;s.Z=np.sign(Y)*np.abs(Y)**1.6*7-.5;z=np.zeros((s.nx*s.ny,3));s.g=Mesh(E,z,z,s.q,dyn=True)
        s.uv=np.stack([s.X,s.Z],-1).reshape(-1,2)
    def y(s,i,t):
        """height of the letter, squash, spin"""
        h=HIT[i];dt=t-h;y=0.;sq=0.;r=0.
        if dt<0:u=max(0,1+dt/.22);y=3.6*(1-u*u) if u>0 else 9.;y=3.6*(1-u**2.2) if dt>-.22 else 9.;sq=-.22*u;r=(1-u)*(.9 if i%2 else -.9)
        else:sq=.42*math.exp(-dt*8.5)*math.cos(dt*30);r=.10*math.exp(-dt*6)*math.sin(dt*27)*(1 if i%2 else -1)
        for b in (2.,2.5,3.,3.5):
            q=t-b
            if b==2.:
                if 1.75<t<2.:u=(t-1.75)/.25;j=4*u*(1-u)*.9;y+=j;sq-=.15*math.sin(u*math.pi)
            elif b-.32<t<b:u=(t-b+.32)/.32;y+=4*u*(1-u)*(.34+.25*hash1(i+b*7));r+=math.sin(u*math.pi)*.22*(hash1(i*3+b)-.5);sq-=.12*math.sin(u*math.pi)
            if q>=0:sq+=.34*math.exp(-q*9)*math.cos(q*30)
        return y,sq,r
    def __call__(s,E,t):
        E.defaults();wi=0 if t<2.5 else 1 if t<3. else 2 if t<3.5 else 3;bg,fc,sd,stc=WORLD[wi]
        if E.si==0:
            H=np.zeros_like(s.X);T=E.ft
            hits=[(HIT[i],LET[i]['x'],.0,.10) for i in range(7)]+[(b,LET[i]['x'],0,.055) for b in(2.,2.5,3.,3.5) for i in range(7)]
            for h,x,z,a in hits:
                d=T-h
                if 0<d<.8:r=np.sqrt((s.X-x)**2+(s.Z-z)**2);H+=a*math.exp(-d*4.2)*np.sin(r*9-d*46)*np.exp(-((r-d*4.6)/(.35+d*1.3))**2)-a*1.1*math.exp(-d*9)*np.exp(-r*r/.10)
            H+=.02*np.sin(s.X*1.3+s.Z*2.)+np.maximum(0,(-s.Z-2.4))**2*.35
            nx=-np.gradient(H,axis=1)/np.gradient(s.X,axis=1);nz_=-np.gradient(H,axis=0)/np.gradient(s.Z,axis=0);l=1/np.sqrt(nx*nx+nz_*nz_+1)
            s.g.update(np.stack([s.X,H,s.Z],-1).reshape(-1,3),np.stack([nx*l,l,nz_*l],-1).reshape(-1,3),uv=s.uv)
        shk=sum(math.exp(-(t-h)*11)*(.03 if h<2 else .05) for h in HIT+[2.,2.5,3.,3.5] if t>=h);sx=shk*math.sin(t*97);sy=shk*math.cos(t*83)
        if t<1.75:
            u=t/1.75;x=keys(t,[(0,-1.75),(1.55,1.66),(1.8,1.8)],lambda u:u);e=np.array([x-.42+.25*math.sin(t*3.6),.20+.13*math.sin(t*5),1.22]);g=np.array([x+.06,.40,0]);fv=46;ro=.13*math.sin(t*3.59);fo=1.22;ap=.012
        else:
            w=expo(pr(1.75,2.06,t));z=mix(1.3,2.42,w)+.10*(t-2);a=mix(.30,-.34,eio(pr(1.95,4.,t),1.4));e=np.array([math.sin(a)*z*1.,mix(.25,.20,w)+.75*pr(2,4,t),math.cos(a)*z]);g=np.array([mix(1.5,0,w),.42,0]);fv=mix(46,60,w);ro=mix(.12,0,w)-.05*math.sin((t-2)*2.);fo=z-.1;ap=.012
            p=ei(pr(3.66,4.,t),3);e=mix(e,np.array([-.02,.43,.40]),p*.97);g=mix(g,np.array([-.05,.42,0]),p);ro+=p*1.1
        e=e+np.array([sx,sy,0]);e[1]=max(e[1],.09)
        E.u.update(uKeyPos=(-4.4,4.2,1.9),uKeyCol=(1.3,1.27,1.2),uAmb=.68,uSky=.8,uFog=.22,uFog0=3.6,uFogCol=tuple(np.array(bg)*1.02));E.keyc=(g[0]*.8,.3,0);E.keyr=1.7 if t<1.8 else 2.5;E.keysize=.9;E.skyr=2.7
        E.cam(e,g,fov=fv,focus=fo,ap=ap,near=.03,far=60,roll=ro)
        E.draw(s.g,'cyc',uBase=bg,uRough=.95,uSheen=0.,uSpec=0.,uWeaveS=2.6,uWeaveN=.5,cast=False,uAmb=.62)
        for i in range(7):
            y,sq,r=s.y(i,t)
            if y>4:continue
            M=tr(LET[i]['x'],y,0)@rz(r)@ry(r*.8)@sc(1+sq*.42,1-sq,1+sq*.42)@tr(0,.398,0)
            E.draw(s.L[i],'letter',M,uBase=tuple(np.array(fc)*.96),uP1=tuple(sd)+(0,),uP0=tuple(stc)+(1.,),uRough=.85,uSheen=.35,uWeaveS=7.,uWeaveN=.45)
        return bg
MATS['cyc']='''void mat_(inout Mat m){vec4 w=texture(uWeave,U*uWeaveS);float ds=length(uCam-P);m.ao=mix(1.,mix(.75,1.,w.z),smoothstep(6.,1.,ds));m.n=bump(m.n,P,U,normalize(vec3((w.xy*2.-1.)*uWeaveN*smoothstep(5.,.8,ds),1.)));}'''
def post(a,t):return srgb(tone(bloom(a,.05,.85),.72))
