import cv2,numpy as np,math
from s12 import *
E=Eng(1240,1800);R=Rose(E)
def mk(b):
    def f(E,t):
        E.defaults();E.env('studio');E.cam((0,-.38,20),(0,-.38,0),fov=2*math.degrees(math.atan(2.34/20)),near=1,far=60);E.u.update(uKeyPos=(-6,8,9),uKeyCol=(2.4,2.3,2.2),uAmb=.55);E.keyr=3;E.keyc=(0,-.4,0);R.draw(E,1e9,1.);return (b,b,b)
    return f
a=[E.frame(mk(b),0,24) for b in(0.,1.)];al=np.clip(1-(a[1]-a[0]).mean(2),0,1);c=srgb(a[0]/np.maximum(al,.02)[...,None])
m=(al<.5).astype('u1');n,l,st,_=cv2.connectedComponentsWithStats(m,connectivity=4);h=np.isin(l,[i for i in range(1,n) if st[i,4]<20000 and st[i,1]+st[i,3]<1000 and l[0,0]!=i]).astype('f4');h=cv2.GaussianBlur(cv2.dilate(h,np.ones((7,7))),(0,0),1.)[...,None]*(1-al[...,None])
c=c*(1-h)+np.array([.42,.03,.09])*h;al=np.maximum(al,h[...,0]);cv2.imwrite(T+'/rose2.png',(np.dstack([c[...,::-1],al])*255).clip(0,255).astype('u1'));ys,xs=np.where(al>.1);print(ys.min(),ys.max(),xs.min(),xs.max(),al.shape)
