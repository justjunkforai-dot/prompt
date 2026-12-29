"""block capitals drawn as satin columns: every stem, bar and bowl is one clean column whose stitches end exactly on the outline. the Y has a long stem.
line(text,W,pitch) -> stitches Nx4 (y up, centred), cap height, letter index per stitch, word is W wide"""
import numpy as np,math
t=.265;b=.205
R=lambda x0,y0,x1,y1:[(x0,y0),(x1,y0),(x1,y1),(x0,y1)]
class L:
    def __init__(s,w):s.w=w;s.parts=[]
    def col(s,P,a=0.,first=0):s.parts.append(('p',np.array(P,float),a,first));return s
    def ring(s,cx,cy,ro,ri,a0,a1,e=2.25):s.parts.append(('r',(cx,cy,ro,ri,a0,a1,e),0,0));return s
def se(r,a,e):c,s=np.cos(a),np.sin(a);k=(np.abs(c/r[0])**e+np.abs(s/r[1])**e)**(-1/e);return np.stack([c*k,s*k],-1)
def glyph(c):
    if c=='I':return L(t).col(R(0,0,t,1))
    if c=='E':w=.77;return L(w).col(R(0,0,t,1)).col(R(t,1-b,w,1),90).col(R(t,.5-b*.46,w*.94,.5+b*.46),90).col(R(t,0,w,b),90)
    if c=='O':return L(1.02).ring(.51,.5,(.51,.515),(.245,.292),math.pi*.75,math.pi*2.75)
    if c=='U':w=.92;return L(w).col(R(0,.40,t,1)).ring(w/2,.40,(w/2,.415),(w/2-t,.190),math.pi,2*math.pi,2.2).col(R(w-t,.40,w,1))
    if c=='D':w=.93;x=.44;return L(w).col(R(0,0,t,1)).col(R(t,1-b,x,1),90).ring(x,.5,(w-x,.5),(w-x-t,.5-b),math.pi/2,-math.pi/2,2.1).col(R(t,0,x,b),90)
    if c=='R':w=.88;x=.52;return L(w+.03).col(R(0,0,t,1)).col(R(t,1-.19,x,1),90).ring(x,.685,(w-x,.315),(w-x-t,.125),math.pi/2,-math.pi/2,2.1).col([(t,.37),(x,.37),(x,.56),(t,.56)],90).col([(.36,.37),(.665,.37),(w+.05,0),(w-.265,0)],0)
    if c=='B':w=.87;x=.52;return L(w).col(R(0,0,t,1)).col(R(t,1-.175,x,1),90).ring(x,.7475,(w-.035-x,.2525),(w-.035-x-t,.0775),math.pi/2,-math.pi/2,2.1).col(R(t,.44,x,.625-.025),90).ring(x,.27,(w-x,.27),(w-x-t,.09),math.pi/2,-math.pi/2,2.1).col(R(t,0,x,.18),90)
    if c=='M':w=1.14;m=w/2;q=.245;return L(w).col(R(0,0,q,1)).col([(q,1),(q+.075,1),(m+.02,.42),(m,.14),(m-.10,.14),(q,.60)],-28).col([(w-q-.075,1),(w-q,1),(w-q,.60),(m+.10,.14),(m,.14),(m-.02,.42)],28).col(R(w-q,0,w,1))
    if c=='Y':w=1.0;j=.50;sl=(1-j)/(w/2-t/2);a=t*1.20;n=1-(w/2-a)*sl;m=w/2;return L(w).col([(0,1),(a,1),(m,n),(m,j-.05),(m-t/2,j)],-24).col([(w-a,1),(w,1),(m+t/2,j),(m,j-.05),(m,n)],24).col([(m-t/2,0),(m+t/2,0),(m+t/2,j),(m,j-.02),(m-t/2,j)])
def clip(P,p,d):
    """longest piece of the line p+k*d inside polygon P"""
    k=[]
    for A,B in zip(P,np.roll(P,-1,0)):
        e=B-A;D=d[0]*e[1]-d[1]*e[0]
        if abs(D)<1e-9:continue
        q=A-p;u=(q[0]*d[1]-q[1]*d[0])/D
        if -1e-9<=u<1-1e-9:k.append((q[0]*e[1]-q[1]*e[0])/D)
    k=sorted(k);return max(((x,y) for x,y in zip(k[::2],k[1::2])),key=lambda z:z[1]-z[0],default=None)
def stitches(c,pit):
    g=glyph(c);o=[]
    for kind,P,a,_ in g.parts:
        if kind=='r':
            cx,cy,ro,ri,a0,a1,e=P;A=np.linspace(a0,a1,400);po=se(ro,A,e);pi_=se(ri,A,e);m=(po+pi_)/2*.86+po*.14;l=np.concatenate([[0],np.cumsum(np.hypot(*np.diff(m,axis=0).T))]);n=max(3,int(round(l[-1]/pit)));aa=np.interp((np.arange(n)+.5)/n*l[-1],l,A);q=np.stack([aa-.05,aa+.05],1);i,j=se(ri,q[:,0],e),se(ro,q[:,1],e);
            if abs(a1-a0)<6:edge=np.minimum(aa-min(a0,a1),max(a0,a1)-aa);s=np.clip(edge/.12,0,1)*.05;i,j=se(ri,aa-s,e),se(ro,aa+s,e)
            o+=[(cx+u[0],cy+u[1],cx+v[0],cy+v[1]) for u,v in zip(i,j)]
        else:
            d=np.array([math.cos(math.radians(a)),math.sin(math.radians(a))]);nn=np.array([-d[1],d[0]]);h=P@nn;lo,hi=h.min(),h.max();n=max(2,int(round((hi-lo)/pit)));order=(np.arange(n)+.5)/n*(hi-lo)+lo
            if a in(0,):order=order[::-1]
            else:order=order[::-1] if nn[0]<0 else order
            for z in order:
                r=clip(P,nn*z,d)
                if r and r[1]-r[0]>.03:o.append((*(nn*z+d*r[0]),*(nn*z+d*r[1])))
    return g.w,np.array(o)
KERN={('Y','O'):-.075,('R','Y'):-.06,('O','U'):.0,('D','E'):.01,('R','O'):-.02,('R','E'):.0}
def line(txt,W,pitch,gap=.125,space=.44):
    def lay(pit):
        x=0;o=[];ix=[]
        for i,c in enumerate(txt):
            if c==' ':x+=space-gap;continue
            w,q=stitches(c,pit);q=q.copy();q[:,[0,2]]+=x;o.append(q);ix+=[i]*len(q);x+=w+gap+KERN.get((c,txt[i+1] if i+1<len(txt) else ''),0)
        return np.vstack(o),np.array(ix),x-gap
    _,_,w=lay(.1);k=W/w;q,ix,w=lay(pitch/k);q=(q-np.array([w/2,.5,w/2,.5]))*k;return q,k,ix
if __name__=='__main__':
    import cv2
    q,h,_=line('YOUR EMBROIDERY',5.6,.0128);print(len(q),h);im=np.full((260,2400,3),225,'u1')
    for k,z in enumerate(q):g=int(40+50*abs(math.sin(k*1.7)));cv2.line(im,(int(z[0]*410+1200),int(130-z[1]*410)),(int(z[2]*410+1200),int(130-z[3]*410)),(g//2,g//2,g),5,cv2.LINE_AA)
    cv2.imwrite('../out/rv/cap.jpg',im)
