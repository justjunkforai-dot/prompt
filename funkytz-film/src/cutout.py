"""people cut-outs from the brand's own product photos: BiRefNet matte + edge colour clean-up. The people themselves are not altered."""
import cv2,numpy as np,onnxruntime as ort,sys,os,time
S='/tmp/claude-0/s/605899061506/scratchpad';O=S+'/assets/ppl/orig/';C=S+'/assets/ppl/cut/'
o=ort.SessionOptions();o.intra_op_num_threads=int(os.environ.get('TH','2'));n=ort.InferenceSession(S+'/assets/models/biref.onnx',o,providers=['CPUExecutionProvider']);nm=n.get_inputs()[0].name
def matte(a):
    h,w=a.shape[:2];x=cv2.resize(a,(1024,1024),interpolation=cv2.INTER_AREA if min(h,w)>1024 else cv2.INTER_CUBIC)[:,:,::-1]/255.;x=((x-[.485,.456,.406])/[.229,.224,.225]).transpose(2,0,1)[None].astype('f4')
    y=n.run(None,{nm:x})[-1].squeeze();y=1/(1+np.exp(-y)) if y.min()<0 or y.max()>1 else y;return cv2.resize(y.astype('f4'),(w,h),interpolation=cv2.INTER_CUBIC).clip(0,1)
for f in sys.argv[1:]:
    t=time.time();p=[O+f+e for e in('.png','.jpg','.webp') if os.path.exists(O+f+e)][0];a=cv2.imread(p);h,w=a.shape[:2];k=min(1,2400/max(h,w));a=cv2.resize(a,None,fx=k,fy=k,interpolation=cv2.INTER_AREA) if k<1 else a
    m=matte(a);cv2.imwrite(C+f+'_m.png',(m*255).astype('u1'));cv2.imwrite(C+f+'_c.png',a);print(f,a.shape,round(time.time()-t,1),flush=True)
