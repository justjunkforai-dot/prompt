"""Machine-embroidery generator: satin columns for any outline, phulkari diamonds, instanced thread geometry"""
from eng import *;import sk,skia
from skimage.morphology import skeletonize
def shape_path(face,txt,size):
    import uharfbuzz as hb
    b=hb.Blob.from_file_path(sk.F+face+'.ttf');f=hb.Font(hb.Face(b));u=f.face.upem;buf=hb.Buffer();buf.add_str(txt);buf.guess_segment_properties();hb.shape(f,buf);sf=sk.font(face,size);p=skia.Path();x=0;k=size/u
    for i,g in zip(buf.glyph_infos,buf.glyph_positions):
        q=sf.getPath(i.codepoint)
        if q:p.addPath(q,x+g.x_offset*k,-g.y_offset*k)
        x+=g.x_advance*k
    return p
def satin(path,W,pitch,R=1400,over=.012,maxlen=.5,smooth=9.):
    """returns stitches (x0,y0,x1,y1) in units where the word is W wide, centred; ordered left to right"""
    b=path.computeTightBounds();s=R/b.width();H=int(b.height()*s)+80;sf=sk.Surf(R+80,H);sf.c.clear(0xFF000000);sf.c.translate(40,40);sf.c.scale(s,s);sf.c.translate(-b.left(),-b.top());sf.c.drawPath(path,sk.P((1,1,1)));m=sf.np()[...,0]>127
    d=cv2.distanceTransform(m.astype('u1'),cv2.DIST_L2,5);gy,gx=np.gradient(cv2.GaussianBlur(d,(0,0),2));a2=np.stack([gx*gx-gy*gy,2*gx*gy],-1)*m[...,None];a2=cv2.GaussianBlur(a2.astype('f4'),(0,0),smooth);an=.5*np.arctan2(a2[...,1],a2[...,0])
    sk_=skeletonize(m)&(d>4);ys,xs=np.where(sk_);pts=np.stack([xs,ys],1).astype(float);pp=pitch/W*R
    # walk the skeleton greedily; emit a stitch each pitch
    from scipy.spatial import cKDTree
    left=np.ones(len(pts),bool);tree=cKDTree(pts);cur=int(np.argmin(pts[:,0]+pts[:,1]*.05));out=[];acc=pp
    n=0
    while left.any():
        left[cur]=False;x,y=pts[cur];acc+=1.2
        if acc>=pp:
            acc-=pp;t=an[int(y),int(x)];ux,uy=math.cos(t),math.sin(t);e=[]
            for sg in(1,-1):
                k=0.
                while True:
                    X,Y=int(x+ux*sg*k),int(y+uy*sg*k)
                    if not(0<=X<m.shape[1] and 0<=Y<m.shape[0]) or not m[Y,X] or k>d[int(y),int(x)]*1.22+3:break
                    k+=1.
                e.append(k*sg+over/W*R*sg)
            if e[0]-e[1]>5:out.append((x+ux*e[1],y+uy*e[1],x+ux*e[0],y+uy*e[0]))
        nb=[i for i in tree.query_ball_point(pts[cur],2.3) if left[i]]
        if nb:cur=min(nb,key=lambda i:np.sum((pts[i]-pts[cur])**2))
        else:
            ii=np.where(left)[0]
            if not len(ii):break
            dd=np.hypot(*(pts[ii]-pts[cur]).T)+2.2*np.maximum(0,pts[ii,0]-pts[cur,0]);cur=int(ii[np.argmin(dd)]);acc=pp
    o=np.array(out);o=(o-np.array([R/2+40,H/2,R/2+40,H/2]))/R*W;o[:,[1,3]]*=-1;return o,H/R*W
def tatami(path,W,pitch,ang=0.,ln=.16,R=1400):
    b=path.computeTightBounds();s=R/b.width();H=int(b.height()*s)+80;sf=sk.Surf(R+80,H);sf.c.clear(0xFF000000);sf.c.translate(40,40);sf.c.scale(s,s);sf.c.translate(-b.left(),-b.top());sf.c.drawPath(path,sk.P((1,1,1)));m=cv2.erode((sf.np()[...,0]>127).astype('u1'),np.ones((9,9)))>0
    u=np.array([math.cos(ang),math.sin(ang)]);v=np.array([-u[1],u[0]]);k=R/W;o=[];C=np.array([R/2+40,H/2]);n=int(1.2*R/(pitch*k))
    for j in range(-n//2,n//2):
        t=np.arange(-R*.75,R*.75,2.);q=C+v*j*pitch*k+t[:,None]*u;x,y=q.astype(int).T;ok=(x>=0)&(y>=0)&(x<m.shape[1])&(y<m.shape[0]);ok[ok]=m[y[ok],x[ok]];e=np.diff(np.concatenate([[0],ok.astype(int),[0]]));
        for a,b_ in zip(np.where(e==1)[0],np.where(e==-1)[0]-1):
            L=(b_-a)*2/k;c=max(1,int(round(L/ln)))
            if L<.03:continue
            z=np.linspace(a,b_,c+1).astype(int);o+=[(*q[z[i]],*q[z[i+1]]) for i in range(c)]
    o=np.array(o);o=(o-np.array([C[0],C[1]]*2))/R*W;o[:,[1,3]]*=-1;return o
def diamond(cx,cy,r,pitch,col,mode=0):
    """phulkari diamond in 4 quadrants with alternating thread direction"""
    o=[];n=max(2,int(r/pitch))
    for i in range(n):
        u=(i+.5)/n*r;g=pitch*.35
        o+=[(cx+u,cy+g,cx+u,cy+r-u),(cx-u,cy-g,cx-u,cy-r+u)];o+=[(cx-g,cy+u,cx-r+u,cy+u),(cx+g,cy-u,cx+r-u,cy-u)]
    o=np.array(o);k=np.hypot(o[:,2]-o[:,0],o[:,3]-o[:,1])>pitch*1.2;return o[k],np.tile(np.array(col),(k.sum(),1))
class Thread:
    """instanced half-round stitches lying on the z=0 plane (z up)"""
    def __init__(s,E,cap,seg=5,sides=5):
        s.E=E;u=np.linspace(-.5,.5,seg+1);a=np.linspace(0,np.pi,sides+1);p=[];n=[];uv=[]
        for x in u:
            q=(1-(2*abs(x))**4)
            for b in a:p.append((x,math.cos(b)*(.5*(.55+.45*q)),(.10+.90*q)*(math.sin(b)*.62)-.10));nx=.35*np.sign(x)*(2*abs(x))**5;n.append(nz((nx*.08,math.cos(b),math.sin(b)*1.2+.001)));uv.append((b/np.pi,x+.5))
        i=np.arange((seg+1)*(sides+1)).reshape(seg+1,sides+1);idx=np.stack([i[:-1,:-1],i[1:,:-1],i[1:,1:],i[:-1,:-1],i[1:,1:],i[:-1,1:]],-1).reshape(-1,3);p=np.array(p);n=np.array(n);c=np.cross(p[idx[0,1]]-p[idx[0,0]],p[idx[0,2]]-p[idx[0,0]])
        if c@n[idx[0,0]]<0:idx=idx[:,::-1]
        s.mesh=Mesh(E,p,n,idx.reshape(-1),np.array(uv));s.cap=cap;s.buf=E.ctx.buffer(reserve=cap*64,dynamic=True);s.n=0
    def set(s,st,cols,w,g=None,lift=None):
        """st Nx4, cols Nx3, w width, g growth 0..1 per stitch"""
        a=st[:,:2];b=st[:,2:];g=np.ones(len(st)) if g is None else g;k=g>.001;a,b,g,cols=a[k],b[k],g[k],cols[k];w=np.broadcast_to(w,(len(st),))[k];z=np.zeros(len(a)) if lift is None else lift[k];b=a+(b-a)*g[:,None];d=b-a;l=np.hypot(*d.T)+1e-9;t=d/l[:,None];c=(a+b)/2;m=np.zeros((len(a),16),'f4')
        m[:,0]=d[:,0];m[:,4]=d[:,1];m[:,1]=-t[:,1]*w;m[:,5]=t[:,0]*w;m[:,10]=w*np.minimum(1.6,.8+l*1.0);m[:,3]=c[:,0];m[:,7]=c[:,1];m[:,11]=z;m[:,12:15]=cols;m[:,15]=l/w;s.n=len(m);s.buf.write(m[:s.cap].tobytes())
MATS['silk']='''void mat_(inout Mat m){vec3 c=IC.rgb;float L=IC.a;vec3 dpx=dFdx(P),dpy=dFdy(P);vec3 T=normalize(dpx*dFdy(U.x)-dpy*dFdx(U.x)+1e-9);float ph=U.x*2.2+U.y*L*.42;float s=fract(ph)-.5;float pf=1.-4.*s*s;float fb=vn(vec2(U.x*13.,U.y*L*.6+IC.a*7.));
m.base=c*mix(.45,1.05,pf)*(.8+.35*fb);m.ao=mix(.35,1.,sin(U.x*3.14159))*smoothstep(0.,.10,min(U.y,1.-U.y)*min(L*.15,3.)+.02);vec3 v=normalize(uCam-P),l=normalize(uKeyPos-P);if(uSpot<.5)l=uKeyDir;T=normalize(T+m.n*s*.35);float th=dot(T,normalize(v+l));float sp=pow(max(0.,1.-th*th),38.),s2=pow(max(0.,1.-th*th),7.);
m.emit=(c*.75+.10)*uKeyCol*(sp*.34+s2*.05)*m.ao*uP0.x;m.rough=.7;}'''
