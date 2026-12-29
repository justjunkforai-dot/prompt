"""sew.py : final render meshes = draped cloth + folded hems + hood rim + cords, with cavity shading"""
import numpy as np;from drape import *
FIT=dict(tee=(1.055,.965,1.03),hoodie=(1.045,.985,1.02))   # boxier street cut
def normals(x,T):
    f=np.cross(x[T[:,1]]-x[T[:,0]],x[T[:,2]]-x[T[:,0]]);n=np.zeros_like(x);[np.add.at(n,T[:,i],f) for i in range(3)];return n/(np.linalg.norm(n,axis=1,keepdims=True)+1e-12)
def smooth(x,T,it=1,lam=.5,fix=None):
    import scipy.sparse as sp;E=np.unique(np.sort(np.vstack([T[:,[0,1]],T[:,[1,2]],T[:,[2,0]]]),axis=1),axis=0);N=len(x);A=sp.coo_matrix((np.ones(2*len(E)),(np.r_[E[:,0],E[:,1]],np.r_[E[:,1],E[:,0]])),shape=(N,N)).tocsr();d=np.asarray(A.sum(1)).ravel()+1e-9
    if fix is not None and len(fix):   # open edges are smoothed along themselves only
        ed=loops(T);a_=[[] for _ in range(N)]
        for i,j in ed:a_[i].append(j);a_[j].append(i)
        v=np.array([i for i in range(N) if len(a_[i])==2]);nb=np.array([a_[i] for i in v]);x=x.copy()
        for _ in range(6):
            for l in(.5,-.52):y=x.copy();y[v]=x[v]+l*(x[nb].mean(1)-x[v]);x=y
    for _ in range(it):
        for l in(lam,-lam*1.04):
            y=x+l*((A@x)/d[:,None]-x)
            if fix is not None:y[fix]=x[fix]
            x=y
    return x,A,d
def cavity(x,n,A,d,it=14):
    y=x
    for _ in range(it):y=(A@y)/d[:,None]
    return ((y-x)*n).sum(1)
def tubeg(p,r,sd=8):
    t=np.gradient(p,axis=0);t/=np.linalg.norm(t,axis=1,keepdims=True);a=np.cross(t,[0,0,1.]);a/=np.linalg.norm(a,axis=1,keepdims=True)+1e-9;b=np.cross(t,a);th=np.linspace(0,2*np.pi,sd+1);nr=a[:,None]*np.cos(th)[None,:,None]+b[:,None]*np.sin(th)[None,:,None];P=p[:,None]+nr*np.broadcast_to(np.asarray(r),(len(p),))[:,None,None];i=np.arange(len(p)*(sd+1)).reshape(len(p),sd+1);q=np.stack([i[:-1,:-1],i[1:,1:],i[1:,:-1],i[:-1,:-1],i[:-1,1:],i[1:,1:]],-1).reshape(-1,3);L=np.concatenate([[0],np.cumsum(np.linalg.norm(np.diff(p,axis=0),axis=1))])
    P_=P.reshape(-1,3);c=np.cross(P_[q[0,1]]-P_[q[0,0]],P_[q[0,2]]-P_[q[0,0]])
    if c@nr.reshape(-1,3)[q[0,0]]<0:q=q[:,::-1]
    return P_,nr.reshape(-1,3),np.stack(np.broadcast_arrays((th/(2*np.pi))[None],L[:,None]),-1).reshape(-1,2),q
def loops(T):
    ed=np.vstack([T[:,[0,1]],T[:,[1,2]],T[:,[2,0]]]);k=np.sort(ed,axis=1);_,i,c=np.unique(k,axis=0,return_index=True,return_counts=True);return ed[i[c==1]]
def make(kind,pocket=.0045):
    r,P=load(kind+'-m');z=np.load(f'{S}/assets/sim/{kind}.npz');T=z['T'];inv=z['inv'];keep=z['keep'];xw=z['xw'].astype('f8');px=r['px'];u=P['uv'].reshape(-1,2)*px;e=P['ext'].reshape(-1,4)/255.;k=P['nrm'].reshape(-1,4)[:,3];md=[P[f'mp{i}'].reshape(-1,4)[:,:3]/127. for i in range(4)];ix=P['index'].reshape(-1,3).astype('i8');ix=ix[keep[ix].all(1)]
    bd=np.unique(loops(T));xw,A,d=smooth(xw,T,2,.45,fix=bd);n=normals(xw,T);cv=cavity(xw,n,A,d);ao=1-np.clip(cv/.0065,0,1)*.42;ao=(A@ao)/d*.5+ao*.5
    if kind=='hoodie':
        w=np.zeros(len(xw));w[inv[keep]]=e[keep,3];s=np.clip((w-.40)/.10,0,1);xw=xw+n*(s*s*(3-2*s)*pocket)[:,None];n=normals(xw,T)
    if kind=='tee':   # keep the chest calm so prints stay readable: ease fold depth where artwork sits
        y=xw[:,2].copy();z0_=y.copy()
        for _ in range(140):y=y+.5*((A@y)/d-y)
        g_=lambda v,a,b:np.clip((v-a)/(b-a),0,1);wx=1-g_(np.abs(xw[:,0]),.125,.19);wy=g_(xw[:,1],-.60,-.44)*(1-g_(xw[:,1],-.10,-.055));wf=np.abs(n[:,2])>.0
        W_=wx*wy*.68;xw[:,2]+=(np.maximum(y,z0_-.004)-z0_)*W_*(z0_>0)+(np.minimum(y,z0_+.004)-z0_)*W_*(z0_<0);n=normals(xw,T)
    # sewn seams sit a little proud and dark: the welded duplicates between front and back piece
    kk=np.full(len(xw),-1.);sm=np.zeros(len(xw),bool);j=inv[keep]
    lo=np.full(len(xw),9.);hi=np.full(len(xw),-9.);np.minimum.at(lo,j,k[keep]);np.maximum.at(hi,j,k[keep]);sm=(lo!=hi)&(lo<9);sd=np.where(sm,1.,0.);sb=np.clip((A@sd)/d*1.6,0,1);rg=sd.copy()   # round the crease the pattern edge leaves down the sleeve and side
    for _ in range(7):rg=np.maximum(rg,(A@rg)/d*1.55).clip(0,1)
    rg=((A@rg)/d+rg)/2;ys=xw;fx=np.zeros(len(xw),bool);fx[bd]=True
    # open edges relax along themselves, so a cuff turns the corner as a clean round instead of leaving a tab
    a_=[[] for _ in range(len(xw))]
    for i,j_ in loops(T):a_[i].append(j_);a_[j_].append(i)
    lv=np.array([i for i in range(len(xw)) if len(a_[i])==2 and kind=='tee' and z['en'][i]>=.3],int);ln_=np.array([a_[i] for i in lv],int).reshape(-1,2);rg[fx&~np.isin(np.arange(len(xw)),lv)]=0
    for _ in range(26):
        yn=ys+.5*((A@ys)/d[:,None]-ys);yn[fx]=ys[fx]
        if len(lv):yn[lv]=ys[lv]+.5*(ys[ln_].mean(1)-ys[lv])
        ys=yn
    eh_=z['eh'];rg=rg*(np.clip((eh_-.78)/.18,0,1) if kind=='hoodie' else 1.)
    xw=xw+(ys-xw)*(rg*.92)[:,None];n=normals(xw,T);xw=xw-n*(sd*.0004)[:,None];n=normals(xw,T);ao=ao*(1-.13*sd-.09*sb*(1-sd))
    parts=[[xw[inv],n[inv],u,np.stack([ao[inv]*np.sqrt(np.clip(e[:,0],.45,1)),e[:,1],e[:,2],e[:,3]],1),k.astype('f8'),[m.copy() for m in md],ix]]
    if kind=='tee':   # the rib collar is a separate, thicker band
        en_=z['en'];b_=np.clip((.185-en_)/.03,0,1)*(en_<.3);xw=xw+n*(b_*.0016)[:,None];n=normals(xw,T);parts[0][0]=xw[inv];parts[0][1]=n[inv]
    # folded hem lip along every open edge
    ow=np.zeros(len(xw),int)-1;ow[inv[keep]]=np.where(keep)[0]
    def lip(xw,n,T,own=None,uv=None,modes=None,kl=3.,depth=.016,th=.0032,skip=None,tp=None):
        ed=loops(T);ed=ed if skip is None else ed[~skip[ed].all(1)];v=np.unique(ed);mp={a:i for i,a in enumerate(v)};di=np.zeros_like(xw);cn=np.zeros(len(xw));f=T[np.isin(T,v).any(1)]
        for a in range(3):
            for b in range(3):
                if a!=b:m=np.isin(f[:,a],v)&~np.isin(f[:,b],v);np.add.at(di,f[m,a],xw[f[m,b]]-xw[f[m,a]])
        D=di[v];D/=np.linalg.norm(D,axis=1,keepdims=True)+1e-9;N=n[v];X=xw[v];rows=[(X,(-D+N*.2)),(X-D*.0016-N*th*.5,-D),(X-N*th,-D*.4-N),(X-N*th*1.1+D*(depth if tp is None else depth*tp[v][:,None]),-N)];h=len(v);q=[]
        for i in range(3):
            for a,b in ed:a,b=mp[a],mp[b];q+=[(i*h+b,i*h+a,(i+1)*h+a),(i*h+b,(i+1)*h+a,(i+1)*h+b)]
        Y=np.vstack([r[0] for r in rows]);M=np.vstack([r[1] for r in rows]);M/=np.linalg.norm(M,axis=1,keepdims=True);K=np.full(len(Y),kl);aoo=np.repeat([.98,.95,.85,.7],h)
        return Y,M,np.tile((uv[v] if uv is not None else X[:,:2]),(4,1))+np.array([5.,0]),np.stack([aoo,np.ones(len(Y)),np.ones(len(Y)),np.zeros(len(Y))],1),K,[np.tile(m[v],(4,1)) if m is not None else np.zeros_like(Y) for m in(modes or [None]*4)],np.array(q)
    mw=[np.zeros((len(xw),3)) for _ in md];uvw=np.zeros((len(xw),2));uvw[inv[keep]]=u[keep]
    for a,m in zip(mw,md):a[inv[keep]]=m[keep]
    # the hoodie neckline is closed by the hood
    T2=T
    parts.append(list(lip(xw,n,T2,uv=uvw,modes=mw,skip=(z['en']<.3) if kind=='hoodie' else None)))
    if kind=='hoodie':
        h=np.load(S+'/assets/sim/hood.npz');hx=h['xw'].astype('f8');HT=h['T'];hx,HA,hd=smooth(hx,HT,2,.45,fix=np.unique(loops(HT)));hn=normals(hx,HT);c=cavity(hx,hn,HA,hd);gi=h['i'];hi_=h['inv'];ctr=np.array([0,.15,0])
        if ((hx-ctr)*hn).sum(1).mean()<0:HT=HT[:,::-1];hn=-hn;c=-c
        ho=1-np.clip(c/.008,0,1)*.45;seam=np.zeros(len(hx));mid=gi[:,gi.shape[1]//2-1:gi.shape[1]//2+1].reshape(-1);seam[hi_[mid]]=1;ho*=1-.3*seam;hu=np.zeros((len(hx),2));nv,nt=gi.shape;hu[hi_[gi]]=np.stack(np.meshgrid(np.linspace(0,.95,nt),np.linspace(0,.42,nv)),-1);rimd=np.ones(len(hx));rimd[hi_[gi]]=np.clip(np.arange(nv)/6.,0,1)[:,None]
        z0=[np.zeros_like(hx)]*4;parts.append([hx,hn,hu+np.array([10,0]),np.stack([ho,rimd,np.ones(len(hx)),np.zeros(len(hx))],1),np.full(len(hx),2.),z0,HT]);tpr=np.ones(len(hx));tpr[hi_[gi]]=np.clip(np.minimum(np.arange(nt),nt-1-np.arange(nt))/10.,.12,1)[None,:];bs=np.zeros(len(hx),bool);bs[hi_[np.r_[gi[:,0],gi[:,-1]]]]=True;l=list(lip(hx,hn,HT,depth=.030,th=.0065,kl=3.,skip=bs,tp=tpr));parts.append(l)
        # cords with metal tips, lying on the chest
        tr_=cKDTree(xw[:,:2]);
        for sg,ln in((-1,.215),(1,.185)):
            yy=np.linspace(-.062,-.062-ln,46);xx=sg*(.026+.016*np.sin(np.linspace(0,2.4,46))+.006*np.sin(np.linspace(0,9,46)+sg));fr=xw[:,2]>0;t3=cKDTree(xw[fr][:,:2]);dd,ii=t3.query(np.stack([xx,yy],1),k=6);zz=xw[fr][ii][...,2].max(1)+.0055;from scipy.ndimage import gaussian_filter1d as gf;zz=np.maximum(gf(zz,3,mode='nearest'),zz);zz[:4]=np.linspace(zz[3]-.012,zz[3],4);p=np.stack([xx,yy,zz],1);im=np.argmin(np.linalg.norm(xw[:,None]-p[None,::9],axis=-1),0);mm=[np.repeat(m[im],9,0)[:46] for m in mw]
            for lo_,hi__,rad,K in((0,40,.0034,8.),(39,46,.0042,9.)):
                a,b,cuv,q=tubeg(p[lo_:hi__],rad);parts.append([a,b,cuv+np.array([20,0]),np.tile([.95,1,1,0],(len(a),1)),np.full(len(a),K),[np.repeat(gf(m,4,axis=0,mode='nearest')[lo_:hi__],9,0) for m in mm],q])
            th=np.linspace(0,2*np.pi,20);c0=p[2]+np.array([0,.002,-.001]);er=np.stack([c0[0]+.0068*np.cos(th),c0[1]+.0068*np.sin(th),np.full(20,c0[2]-.002)],1);a,b,cuv,q=tubeg(er,.0019);parts.append([a,b,cuv+np.array([20,0]),np.tile([1,1,1,0],(len(a),1)),np.full(len(a),9.),[np.tile(m[im[0]],(len(a),1)) for m in mw],q])
    o=0;I=[]
    for q in parts:I.append(np.asarray(q[6])+o);o+=len(q[0])
    c=lambda i:np.vstack([q[i] for q in parts]).astype('f4')*(np.array(FIT[kind],'f4') if i==0 else 1);np.savez(f'{S}/assets/sim/{kind}.mesh.npz',p=c(0),n=c(1),uv=c(2),ext=c(3).clip(0,1),k=np.concatenate([q[4] for q in parts]).astype('f4'),idx=np.vstack(I).astype('u4'),**{f'm{i}':np.vstack([q[5][i] for q in parts]).astype('f4') for i in range(4)});print(kind,'verts',o,'tris',sum(map(len,I)))
if __name__=='__main__':
    import sys;[make(k) for k in sys.argv[1:]]
