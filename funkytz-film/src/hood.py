"""hood worn up on an invisible head: lofted from the neckline, then draped"""
import numpy as np,time;from drape import *
def build(nt=72,nv=46):
    ring=neck('hoodie');v=np.linspace(0,1,nv)**.95;t=np.linspace(-1,1,nt);kv=np.array([0,.22,.45,.68,.86,1.]);Ty=np.interp(v,kv,[.312,.345,.342,.285,.185,.085]);Tz=np.interp(v,kv,[.122,.050,-.050,-.138,-.158,-.122])
    from scipy.ndimage import gaussian_filter1d as gf;Ty=gf(Ty,2.5,mode='nearest');Tz=gf(Tz,2.5,mode='nearest');P=np.zeros((nv,nt,3))
    for i,a in enumerate(v):
        W=.158*max(0,1-a**3.2)**.5;NN=[ring(np.array([-.20+a*(np.pi+.20)]))[0]+np.array([0,.0,(.007 if q_>0 else .001)*max(0,1-a*7)]) for q_ in(-1,1)];T=np.array([0,Ty[i],Tz[i]])
        for j,q in enumerate(t):
            s=1 if q>=0 else -1;u=1-abs(q);n=NN[(s+1)//2]*np.array([s,1,1]);p1=n+np.array([s*W*(.74+.20*min(1,a*4)),.105*(1-a*.6),.030*(1-a)-.03*a]);p2=T+np.array([s*W*1.22,.004,0]);P[i,j]=n*(1-u)**3+3*p1*u*(1-u)**2+3*p2*u*u*(1-u)+T*u**3
    i=np.arange(nv*nt).reshape(nv,nt);q=np.stack([i[:-1,:-1],i[:-1,1:],i[1:,1:],i[:-1,:-1],i[1:,1:],i[1:,:-1]],-1).reshape(-1,3);X=P.reshape(-1,3);_,f,inv=np.unique(np.round(X,5),axis=0,return_index=True,return_inverse=True);inv=inv.reshape(-1);T=inv[q];T=T[(T[:,0]!=T[:,1])&(T[:,1]!=T[:,2])&(T[:,0]!=T[:,2])];x=X[f].copy()
    E,B,_=topo(T);L=np.linalg.norm(x[E[:,0]]-x[E[:,1]],axis=1);LB=np.linalg.norm(x[B[:,0]]-x[B[:,1]],axis=1);w=np.ones(len(x));w[np.unique(inv[np.concatenate([i[:,0],i[:,-1]])])]=0
    rim=np.unique(inv[i[:2].reshape(-1)]);isr=np.zeros(len(x),bool);isr[rim]=True;s=np.where(isr[E].all(1),1.0,1.055);d,g,o,h=body();a=np.where(isr[B].any(1),3e-8,1.6e-6);ii=np.concatenate([E[:,0],B[:,0]]);jj=np.concatenate([E[:,1],B[:,1]]);LL=np.concatenate([L*s,LB*1.03]);A=np.concatenate([np.full(len(E),1e-8),-a]);rng=np.random.default_rng(4);k=rng.permutation(len(ii));x+=rng.normal(size=x.shape)*.0008*w[:,None]
    x0=x.copy();x=solve(x,np.zeros_like(x),w,ii[k],jj[k],LL[k],A[k],d,g,o,h,420,18,1/240.,9.8,.985,.014,.4,0,.6);x=solve(x,np.zeros_like(x),w,ii[k],jj[k],LL[k],A[k],d,g,o,h,100,18,1/240.,9.8,.94,.014,.4,0,0.);print('hood moved mm',np.percentile(np.linalg.norm(x-x0,axis=1)*1000,[50,95,100]).round(1),'box',x.min(0).round(3),x.max(0).round(3))
    np.savez(S+'/assets/sim/hood.npz',xw=x.astype('f4'),T=T,inv=inv,i=i)
if __name__=='__main__':build()
