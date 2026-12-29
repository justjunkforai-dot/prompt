import numpy as np;from skimage import measure
from eng import *
L=10.
def ry(x):r=.115*np.clip(x/3.2,0,1)**.62;e=np.clip((x-7.6)/1.3,0,1);e=e*e*(3-2*e);return np.maximum(r+e*.055,1e-4)
def rz(x):r=.115*np.clip(x/3.2,0,1)**.62;e=np.clip((x-7.6)/1.3,0,1);e=e*e*(3-2*e);return np.maximum(r-e*.022,1e-4)
def smax(a,b,k):h=np.clip(.5+.5*(a-b)/k,0,1);return b*(1-h)+a*h+k*h*(1-h)
HX0,HX1,HR=8.86,9.54,.082
def f(x,y,z):
    a,b=ry(x),rz(x);cap=np.clip((x-9.72)/.28,0,1);q=np.sqrt(np.clip(1-cap**2,1e-4,1));a,b=a*q,b*q;g=(np.sqrt((y/a)**2+(z/b)**2)-1)*np.minimum(a,b)
    dx=x-np.clip(x,HX0,HX1);h=np.sqrt(dx**2+y**2)-HR;gr=np.sqrt((x-np.clip(x,7.7,HX0))**2+y**2)-.035;gr2=np.maximum(-gr,np.abs(z)-(b-.02));g=smax(g,-h,.028)
    return g
def build(E):
    xs=np.linspace(8.0,10.02,300);y=np.linspace(-.2,.2,90);z=np.linspace(-.13,.13,62);X,Y,Z=np.meshgrid(xs,y,z,indexing='ij');F=f(X,Y,Z)
    v,t,_,_=measure.marching_cubes(F,0.,spacing=(xs[1]-xs[0],y[1]-y[0],z[1]-z[0]));v+=np.array([8.0,-.2,-.13]);e=2e-3
    def G(v):x,y,z=v.T;return np.stack([f(x+e,y,z)-f(x-e,y,z),f(x,y+e,z)-f(x,y-e,z),f(x,y,z+e)-f(x,y,z-e)],1)
    for _ in range(3):g=G(v)/(2*e);v=v-(f(*v.T)/(np.sum(g*g,1)+1e-9))[:,None]*g
    n=G(v);n/=np.linalg.norm(n,axis=1,keepdims=True)+1e-12
    # orient triangles outward
    c=np.cross(v[t[:,1]]-v[t[:,0]],v[t[:,2]]-v[t[:,0]]);fl=np.sum(c*n[t[:,0]],1)<0;t[fl]=t[fl][:,::-1]
    m=64;xs=np.concatenate([np.linspace(0,.4,24)**1.0,np.linspace(.42,8.0,90)]);a=np.linspace(0,2*np.pi,m+1);P=np.stack([np.repeat(xs[:,None],m+1,1),ry(xs)[:,None]*np.cos(a),rz(xs)[:,None]*np.sin(a)],-1)
    d=(ry(xs+1e-3)-ry(np.maximum(xs-1e-3,0)))/2e-3;N=np.stack([np.repeat(-np.clip(d,0,1.5)[:,None],m+1,1),np.cos(a)[None]*np.ones((len(xs),1)),np.sin(a)[None]*np.ones((len(xs),1))],-1);N/=np.linalg.norm(N,axis=-1,keepdims=True)
    i=np.arange(len(xs)*(m+1)).reshape(len(xs),m+1);q=np.stack([i[:-1,:-1],i[1:,:-1],i[1:,1:],i[:-1,:-1],i[1:,1:],i[:-1,1:]],-1).reshape(-1,3)
    p1=P.reshape(-1,3);c=np.cross(p1[q[:,1]]-p1[q[:,0]],p1[q[:,2]]-p1[q[:,0]]);bad=np.sum(c*N.reshape(-1,3)[q[:,0]],1)<0;q[bad]=q[bad][:,::-1]
    pos=np.vstack([v,p1]);nr=np.vstack([n,N.reshape(-1,3)]);idx=np.concatenate([t.reshape(-1),(q+len(v)).reshape(-1)]);uv=np.stack([pos[:,0],np.arctan2(pos[:,2],pos[:,1])/(2*np.pi)],1)
    return Mesh(E,pos,nr,idx,uv)
MATS['steel']='''void mat_(inout Mat m){float s=vn(vec2(U.x*3.,U.y*900.))*.5+vn(vec2(U.x*11.,U.y*2600.))*.5;m.rough=uRough*(.7+.7*s);m.n=normalize(m.n+(s-.5)*.05*normalize(cross(m.n,vec3(1,0,0))));}'''
def place(tip,eye,roll=0.):
    """matrix that puts the needle tip and eye-end at two world points (rigid length kept from tip)"""
    d=np.subtract(eye,tip);l=np.linalg.norm(d);x=d/l;up=np.array([0,1.,0]);z=nz(np.cross(x,up));y=np.cross(z,x);m=np.eye(4);s=l/L;m[:3,0]=x*s;m[:3,1]=y*s;m[:3,2]=z*s;m[:3,3]=tip;return m@rx(roll)
