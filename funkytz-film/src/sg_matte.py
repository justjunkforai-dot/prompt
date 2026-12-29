"""clean mattes for the three back photos of the battle shirt: two networks on enlarged photo + local colour unmixing; writes <name>_f.png"""
import cv2,numpy as np,onnxruntime as ort,sys,os,time
S='/tmp/claude-0/s/605899061506/scratchpad';C=S+'/assets/ppl/cut/';W=S+'/w_h2/'
K=3
def net(which,a):
    o=ort.SessionOptions();o.intra_op_num_threads=2;o.enable_cpu_mem_arena=False;o.enable_mem_pattern=False;n=ort.InferenceSession(S+f'/assets/models/{which}.onnx',o,providers=['CPUExecutionProvider']);nm=n.get_inputs()[0].name;h,w=a.shape[:2]
    x=cv2.resize(a,(1024,1024),interpolation=cv2.INTER_CUBIC)[:,:,::-1]/255.;x=((x-[.485,.456,.406])/[.229,.224,.225] if which=='biref' else x-.5).transpose(2,0,1)[None].astype('f4');y=n.run(None,{nm:x});y=(y[-1] if which=='biref' else y[0]).squeeze();y=1/(1+np.exp(-y)) if y.min()<0 or y.max()>1 else y
    return cv2.resize(y.astype('f4'),(w,h),interpolation=cv2.INTER_CUBIC).clip(0,1)
for f in sys.argv[1:]:
    a=cv2.imread(C+f+'_c.png');a=cv2.resize(a,None,fx=K,fy=K,interpolation=cv2.INTER_LANCZOS4)
    for n in(('isnet','biref') if len(sys.argv)>9 else ('biref',)):t=time.time();cv2.imwrite(W+f'{f}_{n}.png',(net(n,a)*255).astype('u1'));print(f,n,round(time.time()-t,1),flush=True)
