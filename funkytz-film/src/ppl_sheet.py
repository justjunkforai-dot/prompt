import cv2,glob,numpy as np,os
fs=sorted(glob.glob('/tmp/claude-0/s/605899061506/scratchpad/assets/ppl/orig/*'));o=[]
for f in fs:
    a=cv2.imread(f)
    if a is None:print('bad',f);continue
    h,w=a.shape[:2];s=min(260/w,300/h);b=cv2.resize(a,(int(w*s),int(h*s)),interpolation=cv2.INTER_AREA);c=np.full((330,260,3),30,'u1');c[:b.shape[0],:b.shape[1]]=b
    cv2.putText(c,os.path.basename(f)[-32:-4],(3,314),0,.40,(255,255,255),1);cv2.putText(c,f'{w}x{h}',(3,327),0,.38,(120,220,255),1);o.append(c)
n=12;o+=[np.zeros_like(o[0])]*((-len(o))%n);r=[np.hstack(o[i:i+n]) for i in range(0,len(o),n)];cv2.imwrite('../out/pp0.jpg',np.vstack(r[:3]));cv2.imwrite('../out/pp1.jpg',np.vstack(r[3:]))
