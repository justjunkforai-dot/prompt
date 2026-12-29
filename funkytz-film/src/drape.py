"""drape.py tee|hoodie|pants : re-sews a garment from its flat pattern and lets it hang: XPBD cloth (stretch from pattern lengths, fold stiffness, gravity, body collision, contracting ribs)"""
import sys,time,numpy as np,numba as nb;from fz import load,S
from scipy.spatial import cKDTree
@nb.njit(cache=True,fastmath=True)
def solve(x,v,w,ei,ej,L,al,sdf,sg,o,h,steps,iters,dt,g,damp,thick,fr,pin,wind):
    n=len(x);m=len(ei);p=x.copy();nx,ny,nz=sdf.shape
    for st in range(steps):
        for i in range(n):
            for a in range(3):p[i,a]=x[i,a]
            if w[i]>0:
                v[i,1]-=g*dt;v[i,2]+=wind*np.sin(st*.021+x[i,0]*9+x[i,1]*5)*dt
                for a in range(3):v[i,a]*=damp;x[i,a]+=v[i,a]*dt
        for it in range(iters):
            for q in range(m):
                k=q if it%2==0 else m-1-q
                i=ei[k];j=ej[k];wi=w[i];wj=w[j]
                if wi+wj==0:continue
                a=x[i,0]-x[j,0];b=x[i,1]-x[j,1];c=x[i,2]-x[j,2];l=np.sqrt(a*a+b*b+c*c)+1e-9
                A=al[k]
                if A<0:   # fold spring: only pushes apart when folded tighter than its rest span
                    if l>=L[k]:continue
                    A=-A
                s=(l-L[k])/(l*(wi+wj+A/(dt*dt)));a*=s;b*=s;c*=s
                x[i,0]-=a*wi;x[i,1]-=b*wi;x[i,2]-=c*wi;x[j,0]+=a*wj;x[j,1]+=b*wj;x[j,2]+=c*wj
            if it%3==2 or it==iters-1:
                for i in range(n):
                    if w[i]==0:continue
                    fx=(x[i,0]-o[0])/h;fy=(x[i,1]-o[1])/h;fz=(x[i,2]-o[2])/h;ix=int(fx);iy=int(fy);iz=int(fz)
                    if ix<0 or iy<0 or iz<0 or ix>=nx-1 or iy>=ny-1 or iz>=nz-1:continue
                    fx-=ix;fy-=iy;fz-=iz;d=0.;gx=0.;gy=0.;gz=0.
                    for a in range(2):
                        for b in range(2):
                            for c in range(2):
                                ww=(fx if a else 1-fx)*(fy if b else 1-fy)*(fz if c else 1-fz);d+=ww*sdf[ix+a,iy+b,iz+c];gx+=ww*sg[ix+a,iy+b,iz+c,0];gy+=ww*sg[ix+a,iy+b,iz+c,1];gz+=ww*sg[ix+a,iy+b,iz+c,2]
                    if d<thick:
                        l=np.sqrt(gx*gx+gy*gy+gz*gz)+1e-9;s=(thick-d)/l;x[i,0]+=gx*s;x[i,1]+=gy*s;x[i,2]+=gz*s
                        for a in range(3):x[i,a]-=(x[i,a]-p[i,a])*fr
        for i in range(n):
            for a in range(3):
                v[i,a]=(x[i,a]-p[i,a])/dt
                if v[i,a]>2.:v[i,a]=2.
                if v[i,a]<-2.:v[i,a]=-2.
    return x
def body(h=.008):
    """analytic mannequin: elliptic torso, shoulders, arms, neck and head as one smooth distance field"""
    f=S+'/assets/sim/sdf2.npz'
    try:z=np.load(f);return z['d'],z['g'],z['o'],h
    except Exception:pass
    o=np.array([-.40,-1.60,-.24]);N=((np.array([.40,.46,.24])-o)/h).astype(int);X,Y,Z=np.meshgrid(*[np.arange(a)*h+o[i] for i,a in enumerate(N)],indexing='ij')
    ty=np.array([-1.0,-.75,-.60,-.50,-.40,-.28,-.18,-.11,-.065,-.035,-.012,.03,.09,.13]);tx=np.array([.165,.172,.168,.155,.146,.156,.170,.176,.166,.130,.088,.062,.060,.058]);tz=np.array([.10,.112,.108,.098,.095,.106,.112,.104,.088,.076,.066,.060,.060,.058]);cz=np.interp(Y,[-.6,-.25,0,.1],[-.005,-.004,-.016,-.004])
    A=np.interp(Y,ty,tx);C=np.interp(Y,ty,tz);r=np.sqrt((X/A)**2+((Z-cz)/C)**2);D=(r-1)*np.minimum(A,C)*.93
    D=np.maximum(D,Y-.13)
    def cap(P,R):
        d=np.full(X.shape,9.);Q=np.stack([X,Y,Z],-1)
        for p,q,a,b in zip(P,P[1:],R,R[1:]):
            p,q=np.array(p),np.array(q);t=np.clip(((Q-p)@(q-p))/((q-p)@(q-p)),0,1);d=np.minimum(d,np.linalg.norm(Q-p-t[...,None]*(q-p),axis=-1)-(a+(b-a)*t))
        return d
    sm=lambda a,b,k:(lambda e:np.minimum(a,b)-e*e*k*.25)(np.maximum(k-np.abs(a-b),0)/k)
    for sg in(-1,1):D=sm(D,cap([(sg*.150,-.075,-.014),(sg*.205,-.22,-.016),(sg*.252,-.37,-.012),(sg*.276,-.60,.040),(sg*.28,-.70,.065)],[.052,.047,.040,.029,.034]),.035)
    H=np.sqrt((X/.088)**2+((Y-.20)/.122)**2+((Z-.012)/.108)**2);D=sm(D,(H-1)*.088,.03)
    D=D.astype('f4');g=np.stack(np.gradient(D,h),-1).astype('f4');np.savez(f,d=D,g=g,o=o);return D,g,o,h
NK=dict(tee=(.084,.075,-.058,.006,-.006),hoodie=(.080,.074,-.052,.012,-.004),pants=(.1,.1,0,0,0))
def neck(kind):
    rx,rz,yf,yb,cz=NK[kind];return lambda a:np.stack([rx*np.sin(a),yb+(yf-yb)*((1+np.cos(a))/2)**1.35,cz+rz*np.cos(a)],-1)
def ringpos(u,f):
    '''pattern neckline -> angle round the neck: 0 centre front, pi centre back. front curve is a deep scoop, back a shallow one'''
    a=np.zeros(len(u))
    for side,(a0,a1) in((1,(0,1.92)),(-1,(np.pi,1.92))):
        for sg in(-1,1):
            m=np.where((f==side)&((u[:,0]>=0)==(sg>0)))[0];x=u[m];y0=u[f==side][:,1].min();o=np.argsort(np.abs(x[:,0])+x[:,1]-y0);q=np.vstack([[0,y0],x[o]]);l=np.cumsum(np.linalg.norm(np.diff(q,axis=0),axis=1));a[m[o]]=sg*(a0+(a1-a0)*l/l[-1])
    return a
def seamv(u,k,ix):
    '''points on the edge of a pattern piece that have a twin on the other piece at a sewn (side / shoulder) edge'''
    b=openv(ix);b=b[k[b]<2];f=b[k[b]==0];g=b[k[b]==1];r=np.zeros(len(u),bool)
    d,i=cKDTree(u[g]).query(u[f]);m=d<2e-4;r[f[m]]=True;r[g[i[m]]]=True
    # hems, cuffs and neck stay open: front and back share the hem line in the pattern but are not sewn there
    P_=HEM['e'];tw=r.copy();r&=(P_[:,1]>.02)&(P_[:,2]>.02)
    ed=np.sort(np.vstack([ix[:,[0,1]],ix[:,[1,2]],ix[:,[2,0]]]),axis=1);kk,c=np.unique(ed,axis=0,return_counts=True);kk=kk[c==1];q=r.copy()
    for a,b_ in((0,1),(1,0)):m=r[kk[:,a]]&tw[kk[:,b_]];q[kk[m,b_]]=True   # the corner where a seam meets a hem
    return q
HEM={}
def walk(T,v,uw,en):
    '''angle of each neckline point from its arc length along the open edge, 0 = centre front'''
    ed=np.sort(np.vstack([T[:,[0,1]],T[:,[1,2]],T[:,[2,0]]]),axis=1);k,c=np.unique(ed,axis=0,return_counts=True);k=k[c==1];S_=set(v.tolist());nx={}
    for i,j in k.tolist():
        if i in S_ and j in S_:nx.setdefault(i,[]).append(j);nx.setdefault(j,[]).append(i)
    s=min(v.tolist(),key=lambda i:(uw[i,1],abs(uw[i,0])));L=[s];p=None
    while True:
        n=[q for q in nx[L[-1]] if q!=p][0] if len(L)>1 or p is None else None;p=L[-1]
        if n==s:break
        L.append(n)
        assert len(L)<=len(v),'neck loop is not closed'
    if uw[L[1],0]<0:L=[L[0]]+L[1:][::-1]
    U=uw[L+[s]];l=np.concatenate([[0],np.cumsum(np.linalg.norm(np.diff(U,axis=0),axis=1))]);c=U[:-1,0]*1.+U[:-1,1]*1.;i1=int(np.argmax(c));i2=int(np.argmax(-U[:-1,0]+U[:-1,1]));a=np.interp(l[:-1],[0,l[i1],l[i2],l[-1]],[0,1.92,2*np.pi-1.92,2*np.pi]);print('neck loop',len(L),'of',len(v));return np.array(L),a
def openv(T):
    ed=np.sort(np.vstack([T[:,[0,1]],T[:,[1,2]],T[:,[2,0]]]),axis=1);k,c=np.unique(ed,axis=0,return_counts=True);return np.unique(k[c==1])
def topo(ix):
    ed=np.vstack([ix[:,[0,1]],ix[:,[1,2]],ix[:,[2,0]]]);op=np.concatenate([ix[:,2],ix[:,0],ix[:,1]]);k=np.sort(ed,axis=1);o=np.lexsort((k[:,1],k[:,0]));k=k[o];op=op[o];same=np.all(k[1:]==k[:-1],axis=1);f=np.concatenate([[True],~same]);E=k[f];B=np.stack([op[:-1][same],op[1:][same]],1);return E,B,k[1:][same]
def run(kind,out,ease=1.03,bend=6e-7,steps=700,iters=14,thick=.006,verbose=True,rib=None,hood=None,seed=1):
    r,P=load(kind+'-m');px=r['px'];p=P['pos'].reshape(-1,4)[:,:3]*px;k=P['nrm'].reshape(-1,4)[:,3];u=(P['uv'].reshape(-1,2)*px).astype('f8');e=P['ext'].reshape(-1,4)/255.;ix=P['index'].reshape(-1,3).astype('i8')
    keep=np.isin(k,(0,1));ix=ix[keep[ix].all(1)];HEM.update(e=e,c=np.zeros(len(e),bool));_,first,inv=np.unique(np.round(np.hstack([p*(0 if kind=='hoodie' else 1),u,(np.where(keep,0,k)*9)[:,None],np.where(seamv(u,k,ix),0,k)[:,None]]),4),axis=0,return_index=True,return_inverse=True);inv=inv.reshape(-1);x=p[first].astype('f8');T=inv[ix]
    E,B,_=topo(T)
    # pattern length of each welded edge, from whichever piece holds it
    from collections import defaultdict
    D={}
    ed=np.vstack([ix[:,[0,1]],ix[:,[1,2]],ix[:,[2,0]]]);l=np.linalg.norm(u[ed[:,0]]-u[ed[:,1]],axis=1);a=np.sort(inv[ed],axis=1)
    for (i,j),q in zip(a.tolist(),l.tolist()):D[(i,j)]=q
    L=np.array([D[tuple(t)] for t in E.tolist()]);eh=np.ones(len(x));eh[inv[keep]]=e[keep,1];en=np.ones(len(x));en[inv[keep]]=e[keep,2];uw=np.zeros((len(x),2));uw[inv[keep]]=u[keep]
    m=(eh[E[:,0]]+eh[E[:,1]])/2;mn=(en[E[:,0]]+en[E[:,1]])/2;du=uw[E[:,0]]-uw[E[:,1]]
    s=np.full(len(E),ease)
    if rib:s=np.where(m<.80,rib,s);s=np.where((m<.80)&(np.abs(uw[E[:,0],0])>.4),rib*.96,s)
    if kind!='pants':s=np.where(mn<.2,.985 if kind=='tee' else 1.,s)
    al=np.where(m<.55,2e-9,2e-8)
    kw_=np.zeros(len(x));kw_[inv[keep]]=k[keep];L_=uw[:,0]<-.02;R_=uw[:,0]>=-.02
    if kind=="hoodie":   # the saved left side was tangled: rebuild it as the mirror of the right
        for kk in(0,1):
            a_=np.where(L_&(kw_==kk))[0];b_=np.where(R_&(kw_==kk))[0];dd,ii=cKDTree(uw[b_]).query(uw[a_]*np.array([-1,1]),k=3);ww=1/(dd+1e-4);ww/=ww.sum(1,keepdims=True);x[a_]=(x[b_][ii]*ww[...,None]).sum(1)*np.array([-1,1,1])
    nk=openv(T);nk=nk[en[nk]<.3];ring=neck(kind);nk,ang=walk(T,nk,uw,en);x[nk]=ring(ang);np.savez(out+'.neck.npz',a=ang,i=nk)
    rng=np.random.default_rng(seed);x+=rng.normal(size=x.shape)*.0006
    # fold springs across each shared edge, flat span from pattern
    LB=np.linalg.norm(uw[B[:,0]]-uw[B[:,1]],axis=1);ok=(LB<.03)&(LB>.004);B=B[ok];LB=LB[ok]*ease*.985;hb=(eh[B[:,0]]+eh[B[:,1]])/2;aB=np.where(hb<.7,bend*.25,bend)
    w=np.ones(len(x));
    if kind=='pants':w[eh*0+x[:,1]>x[:,1].max()-.02]=0
    else:w[nk]=0
    d,g,o,h=body();i=np.concatenate([E[:,0],B[:,0]]);j=np.concatenate([E[:,1],B[:,1]]);LL=np.concatenate([L*s,LB]);A=np.concatenate([al,-aB]);q=rng.permutation(len(i));t=time.time();v=np.zeros_like(x);x0=x.copy()
    x=solve(x,v,w,i[q],j[q],LL[q],A[q],d,g,o,h,int(steps*.8),iters,1/240.,9.8,.992,thick,.25,0,1.2);x=solve(x,v,w,i[q],j[q],LL[q],A[q],d,g,o,h,int(steps*.2),iters,1/240.,9.8,.95,thick,.35,0,0.)
    if verbose:l=np.linalg.norm(x[E[:,0]]-x[E[:,1]],axis=1)/L;print(kind,'%.1fs'%(time.time()-t),'moved mm',np.percentile(np.linalg.norm(x-x0,axis=1)*1000,[50,95,100]).round(1),'stretch',np.percentile(l,[2,50,98]).round(3),'box',x.min(0).round(3),x.max(0).round(3))
    np.savez(out,x=x[inv].astype('f4'),keep=keep,T=T,inv=inv,xw=x.astype('f4'),uw=uw,eh=eh,en=en);return x
if __name__=='__main__':
    k=sys.argv[1];kw=dict(tee=dict(ease=.985,bend=6e-7,iters=20,steps=520),hoodie=dict(ease=1.0,bend=2.2e-6,rib=.86,thick=.010,iters=18,steps=520),pants=dict(ease=1.0,bend=1.2e-6))[k];kw.update({a.split('=')[0]:float(a.split('=')[1]) if '.' in a or 'e' in a.split('=')[1] else int(a.split('=')[1]) for a in sys.argv[2:]});run(k,f'{S}/assets/sim/{k}.npz',**kw)
