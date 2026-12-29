"""Dragon Touch: the claw's torn wrist becomes a long sinewy forearm that always leaves the frame. Grown out of the print's own wrist:
its tendons are mirrored and stretched along the arm, so ink style and grain stay the original."""
import cv2,numpy as np
X0,LEN=312.,186.
def grow(t,PL=820,PT=800):
    """t: RGBA claw sprite -> (bigger RGBA, PL, PT)"""
    h,w=t.shape[:2];R=cv2.getRotationMatrix2D((w/2+200,h/2+200),47,1);R=R@np.array([[1,0,200],[0,1,200],[0,0,1.]]);iR=cv2.invertAffineTransform(R)   # sprite px <-> arm-aligned px
    Y,X=np.mgrid[0:h+PT,0:w+PL].astype('f8');X-=PL;Y-=PT;rx=R[0,0]*X+R[0,1]*Y+R[0,2];ry=R[1,0]*X+R[1,1]*Y+R[1,2]
    d=np.maximum(0,X0-rx);s=d/(1+1.2*np.clip(d/260,0,1))       # stretch grows from 1x to 2.4x
    tri=LEN*(.5-.5*np.cos(np.pi*s/LEN));k=np.clip(d/900,0,1);c=562.;wob=7*np.sin(d/83.)*np.clip(d/160,0,1)+5*np.sin(d/37.+ry/60.)*np.clip(d/200,0,1)
    off=ry-c+38*k*k;v=c+off/(1+.42*k**.8)+wob;sx=np.where(d>0,X0+tri,rx);sy=np.where(d>0,v,ry)
    mx=iR[0,0]*sx+iR[0,1]*sy+iR[0,2];my=iR[1,0]*sx+iR[1,1]*sy+iR[1,2];p=t.astype('f4');p[...,:3]*=p[...,3:]/255.
    o=cv2.remap(p,mx.astype('f4'),my.astype('f4'),cv2.INTER_CUBIC,borderMode=cv2.BORDER_CONSTANT).clip(0,255);a=o[...,3:]
    c_=np.where(a>1,o[...,:3]*255/np.maximum(a,1),18.);return np.dstack([c_,a]).clip(0,255).astype('u1'),PL,PT
if __name__=='__main__':
    from eng import T,S
    t=cv2.cvtColor(cv2.imread(f'{T}/l_claw.png',-1),cv2.COLOR_BGRA2RGBA);o,a,b=grow(t);A=o[...,3:]/255.;i=(o[...,:3]*A+np.array([240,232,215])*(1-A)).astype('u1');cv2.imwrite(S+'/out/fix36_arm.jpg',cv2.resize(i[...,::-1],None,fx=.75,fy=.75,interpolation=cv2.INTER_AREA))
