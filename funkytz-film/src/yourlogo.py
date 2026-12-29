"""group photo: the client's logo comes off the seven spots on the hoodies, a stitched YOUR LOGO badge goes on the five chests. Only the print changes, the people do not."""
import cv2,numpy as np,sk,skia,math
from eng import S,ORANGE,CREAM
C=S+'/assets/ppl/cut/';a=cv2.imread(C+'company-logo-custom-hoodies_1_c.png');h,w=a.shape[:2];rng=np.random.default_rng(4)
SPOT=[(140,218,184,249),(266,263,320,293),(403,212,468,239),(539,258,598,287),(657,232,718,260),(15,336,50,376),(733,357,760,393)]
b=a.copy()
for x0,y0,x1,y1 in SPOT:
    p=a[y0:y1,x0:x1].astype('f4');v=p.max(2);bg=np.median(v[v<np.percentile(v,55)]);m=(v>bg+9)|((p.max(2)-p.min(2))>16);m=cv2.dilate(m.astype('u1'),np.ones((5,5)));M=np.zeros((h,w),'u1');M[y0:y1,x0:x1]=m;b=cv2.inpaint(b,M*255,5,cv2.INPAINT_TELEA)
    g=rng.normal(0,1.6,(y1-y0,x1-x0,1));b[y0:y1,x0:x1]=np.clip(b[y0:y1,x0:x1]+cv2.GaussianBlur(g,(0,0),.6)[...,None]*m[...,None]*2,0,255).astype('u1')
K=3;B=cv2.resize(b,(w*K,h*K),interpolation=cv2.INTER_LANCZOS4).astype('f4');B+=.55*(B-cv2.GaussianBlur(B,(0,0),2.4))
def badge(W=600,H=300):
    s=sk.Surf(W,H);c=s.c;c.clear(0);dash=sk.P(ORANGE,1,stroke=13);dash.setPathEffect(skia.DashPathEffect.Make([34,20],0));c.drawRect(skia.Rect.MakeXYWH(16,16,W-32,H-32),dash)
    for i,t in enumerate(('YOUR','LOGO')):
        p=sk.text_path('dela',t,100,0,0,align='l');q=p.computeTightBounds();k=min((W-110)/q.width(),104/q.height());m=skia.Matrix();m.setScale(k,k);p.transform(m);q=p.computeTightBounds();p.offset(W/2-q.centerX(),(88 if i==0 else 212)-q.centerY());c.drawPath(p,sk.P(CREAM))
    r=sk.straight(s.np());y,x=np.mgrid[:H,:W];st=.86+.16*np.sin((x+y*.55)*.95);r=r.astype('f4');r[...,:3]*=st[...,None];return r  # satin stitch
L=badge();SP=[(159,234,38,4),(294,280,64,8),(437,228,72,2),(569,275,66,9),(689,249,70,5)]
for cx,cy,ww,ro in SP:
    k=ww*K/600;R=cv2.getRotationMatrix2D((300,150),-ro,k);R[0,2]+=cx*K-300;R[1,2]+=cy*K-150;q=L.copy();q[...,:3]*=q[...,3:]/255.;z=cv2.warpAffine(cv2.GaussianBlur(q,(0,0),max(.1,.45/k)),R,(w*K,h*K),flags=cv2.INTER_LINEAR);al=z[...,3:]/255.;rgb=z[...,:3][...,::-1]
    sh=cv2.warpAffine(cv2.GaussianBlur(q[...,3],(0,0),9),R+np.array([[0,0,2.],[0,0,3.]]),(w*K,h*K))[...,None]/255.;B=B*(1-.55*sh);B=B*(1-al)+rgb*.90
cv2.imwrite(C+'team-your-logo_c.png',B.clip(0,255).astype('u1'));m=cv2.imread(C+'company-logo-custom-hoodies_1_i.png',0);cv2.imwrite(C+'team-your-logo_i.png',cv2.resize(m,(w*K,h*K),interpolation=cv2.INTER_CUBIC));cv2.imwrite('../out/yl.jpg',B[200*K:400*K],[1,90])
