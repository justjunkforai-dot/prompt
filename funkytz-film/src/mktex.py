import numpy as np,cv2,os
T='/tmp/claude-0/s/605899061506/scratchpad/tex';rng=np.random.default_rng(3)
def nm(h,k):
    dx=(np.roll(h,-1,1)-np.roll(h,1,1))*k;dy=(np.roll(h,-1,0)-np.roll(h,1,0))*k;n=np.stack([-dx,-dy,np.ones_like(h)],-1);n/=np.linalg.norm(n,axis=-1,keepdims=True);return n
def tilen(n,sx,sy):
    a=rng.normal(size=(n,n)).astype('f4');b=cv2.GaussianBlur(np.tile(a,(3,3)),(0,0),sigmaX=sx,sigmaY=sy)[n:2*n,n:2*n];return b/b.std()
def pack(h,k,a=None):
    n=nm(h,k);z=(h-h.min())/(h.max()-h.min());return np.dstack([n[...,0]*.5+.5,n[...,1]*.5+.5,z,a if a is not None else z]).astype('f4')
# canvas: plain weave, 8x8 yarns
n=1024;c=8;y,x=np.mgrid[0:n,0:n]/n*c
def yarn(u,v,s):  # u across, v along
    f=u%1-.5;w=np.sqrt(np.clip(1-(f/.5)**2,0,1));k=(np.floor(u)+s)%2;return w*.55+w*.45*np.cos(np.pi*(v+k))
wa=yarn(x,y,0);we=yarn(y,x,1);fa=tilen(n,1.2,14);fe=tilen(n,14,1.2);tw=lambda u,v:np.sin((u*3.+v*2.)*2*np.pi)*.05
h=np.where(wa>we,wa+fa*.035+tw(x,y),we+fe*.035+tw(y,x));np.save(T+'/w_canvas.npy',pack(h.astype('f4'),11.,(np.clip(tilen(n,30,30)*.2+.5,0,1))))
# jersey knit: columns of V stitches, 12x12
n=768;c=12;y,x=np.mgrid[0:n,0:n]/n*c;f=x%1;s=np.where(f<.5,1,-1);g=np.abs(f-.5)*2;ph=(y+g*.55)%1;h=np.clip(1-((g-.5)/.5)**2,0,1)**.5*(.55+.45*np.clip(1-((ph-.5)/.42)**2,0,1));h=cv2.GaussianBlur(np.tile(h.astype('f4'),(3,3)),(0,0),1.2)[n:2*n,n:2*n]+tilen(n,2,2)*.03
np.save(T+'/w_knit.npy',pack(h,7.))
print('ok')
