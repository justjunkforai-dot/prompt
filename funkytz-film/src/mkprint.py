import cv2,numpy as np
S='/tmp/claude-0/s/605899061506/scratchpad/';ss=lambda a,b,x:(lambda t:t*t*(3-2*t))(np.clip((x-a)/(b-a),0,1))
def feather(h,w,m=.05):
    y=np.minimum(np.arange(h),np.arange(h)[::-1])/h/m;x=np.minimum(np.arange(w),np.arange(w)[::-1])/w/m;return ss(0,1,np.minimum(y[:,None],x[None]))
def dark(k,lo,hi,gain=1.,crop=None):
    a=cv2.imread(f'{S}sr/out/{k}.png').astype('f4')/255
    if crop:h,w=a.shape[:2];a=a[int(crop[1]*h):int(crop[3]*h),int(crop[0]*w):int(crop[2]*w)]
    bg=np.median(a.reshape(-1,3)[a.reshape(-1,3).max(1)<.16],axis=0) if (a.max(2)<.16).any() else np.zeros(3);m=np.maximum(0,(a-bg)).max(2);al=ss(lo,hi,m)*feather(*m.shape);c=np.clip((a-bg*(1-al[...,None]))/np.maximum(al[...,None],.05),0,1);return np.dstack([np.clip(c*gain,0,1),al])
def light(k,lo=.06,hi=.20,crop=None,sat=1.1):
    a=cv2.imread(f'{S}sr/out/{k}.png').astype('f4')/255
    if crop:h,w=a.shape[:2];a=a[int(crop[1]*h):int(crop[3]*h),int(crop[0]*w):int(crop[2]*w)]
    h,w=a.shape[:2];s=cv2.resize(a,(w//8,h//8),interpolation=cv2.INTER_AREA);K=cv2.getStructuringElement(cv2.MORPH_ELLIPSE,(41,41));bg=cv2.GaussianBlur(cv2.dilate(s,K),(0,0),16);bg=cv2.resize(bg,(w,h));r=np.clip(a/bg,0,1.02);d=np.clip(1-r.min(2),0,1);al=ss(lo,hi,d)*feather(h,w);c=np.clip((r-(1-al[...,None]))/np.maximum(al[...,None],.05),0,1);al=al*(1-ss(.0,.10,.10-d)*0);return np.dstack([c,al])
P=dict(human=dark('human',.10,.34,1.05),king=dark('king',.07,.26,1.1),gold=dark('gold',.06,.22,1.3,(.055,.145,.945,1)),blue=dark('blue',.09,.28,1.2,(.045,.0,1,1)),goku=dark('goku',.05,.2,1.1,(0,0,1,.93)),dealer=light('dealer',.09,.24,(.055,.135,.97,.985)),cute=light('cute',.09,.20),balance=light('balance',.14,.36,(.0,.185,1,1)),panda=light('panda',.10,.22))
ims=[]
for k,a in P.items():
    ys,xs=np.where(a[...,3]>.35);h,w=a.shape[:2];y0,y1=np.percentile(ys,[.05,99.95]);x0,x1=np.percentile(xs,[.05,99.95]);p=12;a=a[max(0,int(y0)-p):int(y1)+p,max(0,int(x0)-p):int(x1)+p];cv2.imwrite(f'{S}tex/p_{k}.png',(a*255).astype('u1'))
    h,w=a.shape[:2];s=min(380/w,430/h);b=cv2.resize(a,(int(w*s),int(h*s)),interpolation=cv2.INTER_AREA);c=np.full((450,400,3),.06 if k in('human','king','heart','gold','blue','goku') else .93,'f4');H,W=b.shape[:2];c[4:4+H,4:4+W]=c[4:4+H,4:4+W]*(1-b[...,3:])+b[...,:3]*b[...,3:];c=(c*255).astype('u1').copy();cv2.putText(c,f'{k} {w}x{h}',(4,445),0,.5,(0,128,255),1);ims.append(c)
while len(ims)%6:ims.append(ims[0]*0)
cv2.imwrite(S+'out/prints.jpg',np.vstack([np.hstack(ims[i:i+6]) for i in range(0,len(ims),6)]))
