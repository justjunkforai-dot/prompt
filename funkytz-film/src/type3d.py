"""Extruded, round-bevelled type from any font outline"""
from eng import *;import sk,skia,mapbox_earcut as ec
def contours(path,tol):
    out=[];it=skia.ContourMeasureIter(path,True) if hasattr(skia,'ContourMeasureIter') else None
    out=[];cur=None;p0=None
    for verb,pts in path:
        n=str(verb)
        if 'kMove' in n:
            if cur is not None and len(cur)>2:out.append(cur)
            cur=[(pts[0].x(),pts[0].y())]
        elif 'kLine' in n:cur.append((pts[1].x(),pts[1].y()))
        elif 'kQuad' in n or 'kConic' in n or 'kCubic' in n:
            q=np.array([(p.x(),p.y()) for p in pts]);L=np.linalg.norm(np.diff(q,axis=0),axis=1).sum();m=max(3,min(28,int(L/tol)))
            for u in np.linspace(0,1,m+1)[1:]:
                r=q.copy()
                while len(r)>1:r=r[:-1]*(1-u)+r[1:]*u
                cur.append(tuple(r[0]))
        elif 'kClose' in n:
            if cur is not None and len(cur)>2:out.append(cur)
            cur=None
    if cur is not None and len(cur)>2:out.append(cur)
    res=[]
    for c in out:
        c=np.array(c);k=np.linalg.norm(c-np.roll(c,1,0),axis=1)>1e-4*abs(c).max()+1e-9;c=c[k]
        if len(c)>2:res.append(c)
    return res
def area(c):x,y=c.T;return .5*np.sum(x*np.roll(y,-1)-np.roll(x,-1)*y)
def inside(p,c):
    x,y=p;X,Y=c.T;X2,Y2=np.roll(X,-1),np.roll(Y,-1);k=((Y>y)!=(Y2>y));xi=np.where(k,(X2-X)*(y-Y)/np.where(k,Y2-Y,1)+X,0);return (np.sum(k&(x<xi))%2)==1
def extrude(cs,depth,bev,rings=4,back=True):
    """cs: contours (y up). returns p,n,idx,k(0 face,1 bevel/side)"""
    A=[area(c) for c in cs];nest=[sum(inside(c[0],d) for j,d in enumerate(cs) if j!=i) for i,c in enumerate(cs)];cs=[c if (a>0)==(q%2==0) else c[::-1] for c,a,q in zip(cs,A,nest)]
    P=[];Nn=[];I=[];K=[];o=0
    ths=np.linspace(0,np.pi/2,rings+1)
    offs=[]
    for c in cs:
        d1=c-np.roll(c,1,0);d1/=np.linalg.norm(d1,axis=1,keepdims=True)+1e-12;d2=np.roll(d1,-1,0);n1=np.stack([d1[:,1],-d1[:,0]],1);n2=np.stack([d2[:,1],-d2[:,0]],1);m=n1+n2;l=np.linalg.norm(m,axis=1,keepdims=True)+1e-9;m/=l;cosh=np.clip(np.sum(m*n1,1,keepdims=True),.45,1);offs.append((c,m/cosh,n1,n2,np.sum(n1*n2,1)))
    hz=depth/2
    for c,m,n1,n2,dt in offs:
        # each vertex is split into two (incoming / outgoing normals) when the corner is sharp
        sharp=dt<.80;nA=np.where(sharp[:,None],n1,m);nB=np.where(sharp[:,None],n2,m);nA/=np.linalg.norm(nA,axis=1,keepdims=True);nB/=np.linalg.norm(nB,axis=1,keepdims=True);n=len(c)
        prof=[(bev*(1-math.cos(0))*0+(-bev)*(1-math.sin(a)),hz-bev*(1-math.cos(a)),math.sin(a),math.cos(a)) for a in ths]  # (offset outward (<=0), z, radial normal, z normal)
        prof=prof+[(x,-z,r,-q) for x,z,r,q in prof[::-1]] if back else prof+[(0,-hz,1,0)]
        base=o
        for x,z,r,q in prof:
            v=c+m*x;p3=np.column_stack([v,np.full(n,z)]);P+=[p3,p3];Nn+=[np.column_stack([nA*r,np.full(n,q)]),np.column_stack([nB*r,np.full(n,q)])];K.append(np.ones(2*n));o+=2*n
        j=np.arange(n);jn=(j+1)%n
        for k in range(len(prof)-1):
            a=base+k*2*n+n+j;b=base+k*2*n+jn;a2=base+(k+1)*2*n+n+j;b2=base+(k+1)*2*n+jn;I.append(np.stack([a,a2,b2,a,b2,b],1).reshape(-1))
    # caps: group outer contours with their holes
    for i,c in enumerate(cs):
        if nest[i]%2:continue
        grp=[i]+[j for j in range(len(cs)) if nest[j]==nest[i]+1 and inside(cs[j][0],c)]
        V=np.vstack([offs[j][0]-offs[j][1]*bev for j in grp]);R=np.cumsum([len(cs[j]) for j in grp]);T_=ec.triangulate_float64(V,R.astype('u4')).reshape(-1,3)
        e1=V[T_[:,1]]-V[T_[:,0]];e2=V[T_[:,2]]-V[T_[:,0]];f=(e1[:,0]*e2[:,1]-e1[:,1]*e2[:,0])<0;T_[f]=T_[f][:,::-1]
        for z,nn,fl in ((hz,1,0),(-hz,-1,1)) if back else ((hz,1,0),):
            P.append(np.column_stack([V,np.full(len(V),z)]));Nn.append(np.tile([0,0,nn],(len(V),1)).astype(float));K.append(np.zeros(len(V)));I.append((T_[:,::-1] if fl else T_).reshape(-1)+o);o+=len(V)
    return np.vstack(P),np.vstack(Nn),np.concatenate(I),np.concatenate(K)
def text3d(E,face,txt,h=1.,depth=.22,bev=.02,track=0.,center=True,letters=False,**k):
    """cap height h, centred on x and y. returns Mesh with .w width (or list of (mesh,x,w))"""
    _,b,_=sk.glyph(face,'H',**k);s=h/b.height();res=[];x=0;f=sk.font(face,1000,**k)
    gs=[]
    for ch in txt:
        g=f.textToGlyphs(ch);w=f.getWidths(g)[0];p=f.getPath(g[0]) if ch!=' ' else None;gs.append((ch,p,x,w));x+=w+track*1000
    W=(x-track*1000);out=[]
    P_,N_,I_,K_=[],[],[],[];o=0
    for ch,p,x0,w in gs:
        if p is None or p.isEmpty():continue
        cs=[c*np.array([s,-s]) for c in contours(p,16.)];cx=(w/2)*s;cs=[c-np.array([cx,h/2]) for c in cs];a,b_,i,kk=extrude(cs,depth,bev);X=(x0+w/2-W/2)*s
        if letters:m=Mesh(E,a,b_,i,uv=a[:,:2].copy(),k=kk);out.append((m,X,w*s,ch))
        else:P_.append(a+[X,0,0]);N_.append(b_);I_.append(i+o);K_.append(kk);o+=len(a)
    if letters:return out
    p=np.vstack(P_);m=Mesh(E,p,np.vstack(N_),np.concatenate(I_),uv=p[:,:2].copy(),k=np.concatenate(K_));m.w=W*s;return m
# polished metal; micro scratches keep it from looking synthetic. uP0.x brushed amount
MATS['chrome']='''void mat_(inout Mat m){float s=vn(U*vec2(8.,420.))*.6+vn(U*vec2(23.,1300.))*.4;m.rough=uRough*(.75+.5*s);m.n=normalize(m.n+(s-.5)*uP0.x*vec3(0,1,0)*(1.-K*.7));}'''
MATS['paint']='void mat_(inout Mat m){m.base=mix(uBase,uP0.rgb,K);}'
MATS['bok']='void mat_(inout Mat m){float d=length(U-.5)*2.;m.base=vec3(0);m.ao=0.;m.a=d<1.?1.:0.;m.emit=uEmit*(.75+.5*smoothstep(.6,.95,d))*smoothstep(1.,.93,d);}'
