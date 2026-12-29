"""natural tones for the battle: fine lines from the fused artwork, light and dark of every face as in the real prints -> w_h2/fused2.npy"""
import cv2,numpy as np
S='/tmp/claude-0/s/605899061506/scratchpad/';G=lambda a,s:cv2.GaussianBlur(a,(0,0),s)
z=np.load(S+'w_h2/reg.npz');n=np.load(S+'w_h2/fused.npy');v=(z['v4']*.40+z['v2']*.25+z['v0']*.35);u=(z['u4']+z['u2']+z['u0'])/3
F=np.clip(n,0,1.15);sg=15.;E=.05;R=(F+E)/(G(F,sg)+E);b=G(v,sg*.55)*.5+G(u,sg*.55)*.5;o=(b+.045)*np.clip(R,.10,2.4)**.92-.045;o=o*.80+v*.20;o=np.clip(o,0,1.2)
lo,hi=np.percentile(o[1250:2100,200:1900],(2,99.5));o=np.clip((o-lo)/(hi-lo),0,1.2);np.save(S+'w_h2/fused2.npy',o.astype('f4'));print(o.min(),o.max(),lo,hi)
c=lambda a,x,y:(np.clip(a[y:y+520,x:x+700],0,1)**.85*255).astype('u1')
cv2.imwrite(S+'out/h2_t.jpg',np.vstack([np.hstack([c(q,x,y) for q in(n,o,v)]) for x,y in((380,1230),(1000,1580),(60,1560))]))
