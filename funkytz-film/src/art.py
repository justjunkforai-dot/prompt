import sys,os;os.chdir('/tmp/claude-0/s/605899061506/scratchpad/sr');sys.argv=['x','realesrgan-x4plus','3']
exec(open('up.py').read())
C='../assets/ppl/orig/'
import glob
for f,b in(('saragarhi-1897_2',(.255,.12,.885,.885)),('saragarhi-1897_4',(.29,.27,.80,.87))):
    a=cv2.imread([x for x in glob.glob(C+f+'.*')][0]);h,w=a.shape[:2];x0,y0,x1,y1=int(b[0]*w),int(b[1]*h),int(b[2]*w),int(b[3]*h);a=a[y0:y1,x0:x1];h,w=a.shape[:2];T,P=150,12;p=cv2.copyMakeBorder(a,P,P,P,P,cv2.BORDER_REFLECT);o=np.zeros((h*4,w*4,3),'f4');t=time.time()
    for y in range(0,h,T):
        for x in range(0,w,T):hh,ww=min(T,h-y),min(T,w-x);o[y*4:(y+hh)*4,x*4:(x+ww)*4]=run(p[y:y+hh+2*P,x:x+ww+2*P])[P*4:(P+hh)*4,P*4:(P+ww)*4]
    l=cv2.resize(a,(w*4,h*4),interpolation=cv2.INTER_LANCZOS4).astype('f4');cv2.imwrite(f'../assets/ppl/art_{f[-1]}.png',(o*.7+l*.3).clip(0,255).astype('u1'));print(f,o.shape,round(time.time()-t),flush=True)
