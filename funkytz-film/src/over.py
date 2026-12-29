"""s02first.png with twice the field of view, so the picture still fills the screen while the lens is coming out of the needle's eye"""
import eng,s02,math,cv2,numpy as np,time,sys
def make(W,H,k,N):
    E=eng.Eng(W,H);SH=s02.Shot(E);E.env(SH.ENV);c=E.cam
    def cam(e,g,**kw):kw['fov']=math.degrees(2*math.atan(k*math.tan(math.radians(kw.get('fov',35))/2)));return c(e,g,**kw)
    E.cam=cam;t=(.5*s02.Shot.SHUT+.004)/30;a=E.frame(SH,t,N,s02.Shot.SHUT,30);return a,t
t0=time.time();a,t=make(3840,2160,2.,18);b=s02.post(a,t).clip(0,1)
c,_=make(1920,1080,1.,30);c=s02.post(c,t).clip(0,1);H,W=c.shape[:2];X=np.minimum(np.arange(W),W-1-np.arange(W))[None];Y=np.minimum(np.arange(H),H-1-np.arange(H))[:,None];m=np.clip(np.minimum(X,Y)/90.,0,1);m=(m*m*(3-2*m))[...,None];z=b[540:1620,960:2880];print('mismatch',float(np.abs(z-c).mean()),'mean ratio',float(c.mean()/z.mean()));b[540:1620,960:2880]=z*(1-m)+c*m
cv2.imwrite(eng.S+'/feed/s02over.png',(b*255+.5).astype('u1')[:,:,::-1]);cv2.imwrite('../out/over.jpg',cv2.resize((b*255).astype('u1')[:,:,::-1],(1280,720),interpolation=cv2.INTER_AREA));print(round(time.time()-t0,1),'s')
