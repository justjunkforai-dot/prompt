"""rose v2 as pictures for real clothes: ../tex/rv_KIND.png (light, straight alpha, solid) and ../tex/rv_KIND_t.png (thread direction)"""
import sys;from eng import *;import rosev2
SC=330
def go(kind):
    r=rosev2.build(kind);st=r['st'];x0,x1=min(st[:,0].min(),st[:,2].min())-.06,max(st[:,0].max(),st[:,2].max())+.06;y0,y1=min(st[:,1].min(),st[:,3].min())-.06,max(st[:,1].max(),st[:,3].max())+.06
    W,H=int((x1-x0)*SC),int((y1-y0)*SC);E=Eng(W,H,2048);R=rosev2.Rose2(E,r);cx,cy=(x0+x1)/2,(y0+y1)/2;hh=(y1-y0)/2
    def mk(b):
        def f(E,t):
            E.defaults();E.env('studio');E.cam((cx,cy,40),(cx,cy,0),fov=2*math.degrees(math.atan(hh/40)),near=20,far=60);E.u.update(uKeyPos=(cx-6,cy+8,8),uKeyCol=(2.5,2.4,2.25),uAmb=.50);E.keyr=hh*1.35;E.keyc=(cx,cy,0);E.keysize=.8;R.draw(E,1e9,1.);return (b,b,b)
        return f
    a=[E.frame(mk(b),0,20) for b in(0.,1.)];al=np.clip(1-(a[1]-a[0]).mean(2),0,1);c=a[0]/np.maximum(al,.02)[...,None]
    # solid: tiny gaps between threads are filled with the colour next to them
    q=(al>.45).astype('u1');cl_=cv2.morphologyEx(cv2.copyMakeBorder(q,30,30,30,30,cv2.BORDER_CONSTANT),cv2.MORPH_CLOSE,cv2.getStructuringElement(cv2.MORPH_ELLIPSE,(9,9)))[30:-30,30:-30];w=np.clip((al-.5)*2,0,1)[...,None];n=cv2.GaussianBlur(c*w,(0,0),3)/np.maximum(cv2.GaussianBlur(w[...,0],(0,0),3),1e-3)[...,None]*.7
    k=np.clip((.95-al)/.4,0,1)[...,None]*(cv2.erode(cl_,np.ones((5,5)))>0)[...,None];c=c*(1-k)+n*k;al=np.maximum(al,cv2.GaussianBlur(cv2.erode(cl_,np.ones((3,3))).astype('f4'),(0,0),1.));c=np.where((al>.02)[...,None],c,n)
    c=srgb(tone(c,.76));cv2.imwrite(T+f'/rv_{kind}.png',(np.dstack([c[...,::-1],al])*255+.5).clip(0,255).astype('u1'))
    t=np.zeros((H,W,3),'f4');P=lambda x,y:(int((x-x0)*SC*16),int((y1-y)*SC*16))
    for q in st:a_=2*math.atan2(q[3]-q[1],q[2]-q[0]);cv2.line(t,P(q[0],q[1]),P(q[2],q[3]),(1.,.5+.5*math.sin(a_),.5+.5*math.cos(a_)),7,cv2.LINE_8,4)
    cv2.imwrite(T+f'/rv_{kind}_t.png',(t*255).astype('u1'));np.save(T+f'/rv_{kind}_box.npy',np.array([x0,y0,x1,y1]));print(kind,W,H,(x0,y0,x1,y1),flush=True)
if __name__=='__main__':
    for k in sys.argv[1:] or ['std','chest','climb','pocket']:go(k)
