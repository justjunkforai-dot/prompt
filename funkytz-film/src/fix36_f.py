"""Letter drop, re-cut glyphs. F: shorter, lower, slimmer middle arm so the counter stays wide open (no more P). U: arms no longer kiss at the top."""
import numpy as np
def _split(uv,t,r):
    """pieces of the flat pattern left after cutting away everything outside r (duplicated outline points welded)"""
    from scipy.sparse import coo_matrix;from scipy.sparse.csgraph import connected_components as cc
    key=np.unique(np.round(uv*4000).astype(int),axis=0,return_inverse=True)[1].reshape(-1)
    e=np.vstack([t[:,[0,1]],t[:,[1,2]],t[:,[2,0]]]);e=e[r[e].all(1)];k=key.max()+1;c=cc(coo_matrix((np.ones(len(e)),(key[e[:,0]],key[e[:,1]])),shape=(k,k)),directed=False)[1][key]
    return c,[i for i in np.unique(c[r]) if (r&(c==i)).sum()>150]
def _nr(q,t):
    a=np.cross(q[t[:,1]]-q[t[:,0]],q[t[:,2]]-q[t[:,0]]);o=np.zeros_like(q);[np.add.at(o,t[:,j],a) for j in range(3)];return o/(np.linalg.norm(o,axis=1,keepdims=True)+1e-12)
def _fix(p,q,n,t):o=n+(_nr(q,t)-_nr(p,t));return o/(np.linalg.norm(o,axis=1,keepdims=True)+1e-12)
S3=lambda w:(lambda w:w*w*(3-2*w))(np.clip(w,0,1))
def open_f(p,n,uv,ext,idx):
    p=p.astype('f8');t=np.asarray(idx).reshape(-1,3);x0=-.150;r=p[:,0]>x0+.004;c,ids=_split(uv,t,r);ids.sort(key=lambda i:-uv[r&(c==i),1].mean());q=p.copy();a=ext.copy()
    m=r&(c==ids[1]);L=.42;s=np.clip((p[m,0]-x0)/L,0,1.2);w=S3(s/.75);ax=-.055+.050*s
    q[m,0]=x0+L*(.60*s+.40*.22*(1-np.exp(-s/.22)));q[m,1]=ax-.085*w+(p[m,1]-ax)*(1-.17*w);q[m,2]=p[m,2]*(1-.08*w)
    b=r&(c==ids[0]);s=np.clip((p[b,0]-x0)/.435,0,1.2);w=S3((s-.2)/.7);ty=.330-.135*s;q[b,1]=ty+(p[b,1]-ty)*(1-.12*w)+.014*w
    k=(m|b)&(p[:,0]>.10);a[k,0]=np.maximum(ext[k,0],.62);return q,_fix(p,q,n,t),a
def open_u(p,n,uv,ext,idx):
    p=p.astype('f8');t=np.asarray(idx).reshape(-1,3);r=uv[:,1]>.0;c,ids=_split(uv,t,r);ids.sort(key=lambda i:uv[r&(c==i),0].mean());q=p.copy();a=ext.copy()
    for i,sg in zip((ids[0],ids[-1]),(-1,1)):m=r&(c==i);w=S3(p[m,1]/.40);q[m,0]+=sg*.046*w;q[m,0]-=sg*.0*w
    k=r&(p[:,1]>.2);a[k,0]=np.maximum(ext[k,0],.6);return q,_fix(p,q,n,t),a
