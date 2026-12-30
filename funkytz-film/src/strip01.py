"""five prints side by side: the clothes that glide over the needle as reflections in s01 (no faces: a round needle would bend them)"""
import plan,cv2,numpy as np
L=[('s05',65,120,106,312),('s09',107,0,158,268),('s09',78,338,186,300),('s05',178,115,182,396),('s07',395,108,38,404)]
o=[]
for n,i,x,y,w in L:
    a=cv2.imread(plan.path(n,i));h=int(w*3/2.4);c=cv2.resize(a[y*3:y*3+h,x*3:(x+w)*3],(1200,500),interpolation=cv2.INTER_AREA if w>400 else cv2.INTER_CUBIC);c[:,:6]=6;c[:,-6:]=6;o.append(c)
cv2.imwrite(plan.S+'/tex/strip01.png',np.hstack(o))
