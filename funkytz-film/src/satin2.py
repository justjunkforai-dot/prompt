"""satin columns stroke by stroke: skeleton graph, spurs pruned, square ends that stop on the outline, neat loops"""
from stitch import *
from scipy.ndimage import gaussian_filter1d as gf,label
K8=np.array([[1,1,1],[1,0,1],[1,1,1]],'u1')
def split(sk):
    nb=cv2.filter2D(sk.astype('u1'),-1,K8,borderType=cv2.BORDER_CONSTANT)*sk;J=cv2.dilate(((nb>2)&sk).astype('u1'),np.ones((3,3)));jl,nj=label(J,np.ones((3,3)));bl,n=label(sk&(J==0),np.ones((3,3)));B=[]
    for i in range(1,n+1):
        ys,xs=np.where(bl==i);P=np.stack([xs,ys],1).astype(float)
        if len(P)<2:
            c=np.unique(jl[max(0,ys[0]-2):ys[0]+3,max(0,xs[0]-2):xs[0]+3]);B.append((P,[int(q) for q in c if q],xs,ys));continue
        D=np.abs(P[:,None]-P[None]).max(2);deg=(D==1).sum(1);st=np.where(deg<=1)[0];cur=int(st[0]) if len(st) else 0;left=np.ones(len(P),bool);o=[cur];left[cur]=False
        while left.any():
            d=np.where(left,((P-P[cur])**2).sum(1),1e9);k=int(np.argmin(d))
            if d[k]>9:break
            cur=k;left[k]=False;o.append(k)
        P=P[o];e=[]
        for q in(P[0],P[-1]):
            x,y=q.astype(int);c=[c_ for c_ in np.unique(jl[max(0,y-2):y+3,max(0,x-2):x+3]) if c_];e.append(int(c[0]) if c else 0)
        B.append((P,e,xs,ys))
    return B,jl
def satin2(path,W,pitch,R=1400,over=.010,order=None):
    b=path.computeTightBounds();s=R/b.width();H=int(b.height()*s)+80;sf=sk.Surf(R+80,H);sf.c.clear(0xFF000000);sf.c.translate(40,40);sf.c.scale(s,s);sf.c.translate(-b.left(),-b.top());sf.c.drawPath(path,sk.P((1,1,1)));m=sf.np()[...,0]>127
    d=cv2.distanceTransform(m.astype('u1'),cv2.DIST_L2,5);S_=skeletonize(m)
    for _ in range(4):
        B,jl=split(S_);cut=False
        for P,e,xs,ys in B:
            if len(e)==2 and (e[0]==0)!=(e[1]==0):
                j=P[0] if e[0] else P[-1];r=d[int(j[1]),int(j[0])]
                if len(P)<1.25*r+4:S_[ys,xs]=False;cut=True
        # drop leftover junction blobs that no longer join three strokes
        S_=skeletonize(S_)
        if not cut:break
    B,jl=split(S_);pp=pitch/W*R;C=[]
    for P,e,_,_ in B:
        if len(P)<6:continue
        r=np.median(d[P[:,1].astype(int),P[:,0].astype(int)]);loop=e[0] and e[0]==e[1]
        Q=np.stack([gf(P[:,i],max(3.,r*.28),mode='nearest') for i in(0,1)],1)
        for end in(0,1):
            if e[end]:
                if not loop:  # run on into the crossing stroke
                    q=Q if end else Q[::-1];cu_=int(min(r*1.0,max(0,(len(P)-r*.9)*.45)));q=q[:len(q)-cu_];t=nz(q[-1]-q[-min(len(q),int(r*.7)+3)]);q=np.vstack([q,q[-1]+t*np.arange(1,cu_*1.05+r*.40)[:,None]]);Q=q if end else q[::-1]
                continue
            q=Q if end else Q[::-1];k=min(int(r*.75),len(q)//3);q=q[:len(q)-k];t=nz(q[-1]-q[-min(len(q),int(r*1.3)+3)]);L=[]
            for a in np.arange(1.,r*4):
                p=q[-1]+t*a;L.append(p)
                nrm=np.array([-t[1],t[0]]);hit=[0<=int(p[1]+nrm[1]*z)<m.shape[0] and 0<=int(p[0]+nrm[0]*z)<m.shape[1] and m[int(p[1]+nrm[1]*z),int(p[0]+nrm[0]*z)] for z in(-r*.5,0,r*.5)]
                if sum(hit)<2:break
            q=np.vstack([q,np.array(L[:-1]).reshape(-1,2)]);Q=q if end else q[::-1]
        C.append((Q,r,loop))
    C.sort(key=lambda q:q[0][:,0].mean() if order is None else order(q[0]));out=[]
    for Q,r,loop in C:
        if Q[0,0]>Q[-1,0]+2 or (abs(Q[0,0]-Q[-1,0])<=r and Q[0,1]>Q[-1,1]):Q=Q[::-1]
        l=np.concatenate([[0],np.cumsum(np.hypot(*np.diff(Q,axis=0).T))]);n=max(2,int(l[-1]/pp));u=(np.arange(n)+.5)/n*l[-1];x=np.interp(u,l,Q[:,0]);y=np.interp(u,l,Q[:,1]);T=np.stack([gf(np.gradient(x),max(1.5,r*.35/pp),mode='nearest'),gf(np.gradient(y),max(1.5,r*.35/pp),mode='nearest')],1);T/=np.linalg.norm(T,axis=1)[:,None]+1e-9
        for i in range(n):
            ux,uy=-T[i,1],T[i,0];e=[];lim=r*1.42+3
            for sg in(1,-1):
                k=0.;
                while k<=lim:
                    X,Y=int(x[i]+ux*sg*k),int(y[i]+uy*sg*k)
                    if not(0<=X<m.shape[1] and 0<=Y<m.shape[0]) or not m[Y,X]:break
                    k+=.5
                e.append((min(k,lim)+over/W*R)*sg)
            if e[0]-e[1]>r*.5:out.append((x[i]+ux*e[1],y[i]+uy*e[1],x[i]+ux*e[0],y[i]+uy*e[0]))
    # any part of the letter no stroke reached: straight rows
    cv=np.zeros(m.shape,'u1')
    for q in out:cv2.line(cv,(int(q[0]),int(q[1])),(int(q[2]),int(q[3])),1,max(2,int(pp*1.7)))
    un=((m)&(cv==0)).astype('u1');un=cv2.morphologyEx(un,cv2.MORPH_OPEN,np.ones((9,9)));n,l,sta,ce=cv2.connectedComponentsWithStats(un)
    for i in range(1,n):
        x0,y0,ww,hh,ar=sta[i]
        if ar<260:continue
        zone=cv2.dilate((l==i).astype('u1'),np.ones((25,25)))&m;add=[]
        for y_ in np.arange(y0-2,y0+hh+pp*.6,pp):
            y_=int(min(y_,m.shape[0]-1));q=np.where(zone[y_])[0]
            if len(q)>8:add.append((q[0]-over/W*R,y_,q[-1]+over/W*R,y_))
        k=int(np.argmin([math.hypot((q[0]+q[2])/2-ce[i][0],(q[1]+q[3])/2-ce[i][1]) for q in out]));out=out[:k+1]+add+out[k+1:];print('patch',x0,y0,ww,hh,len(add))
    o=np.array(out);o=(o-np.array([R/2+40,H/2,R/2+40,H/2]))/R*W;o[:,[1,3]]*=-1;return o,H/R*W
if __name__=='__main__':
    p=shape_path('baloo','ਪੰਜਾਬ',1000);a,_=satin(p,4.4,.0185);o,h=satin2(p,4.4,.0185);print(len(a),len(o),h);im=np.zeros((1000,2000,3),'u1')
    for k,q in enumerate(o):c=int(120+100*abs(math.sin(k*1.7)));cv2.line(im,(int(1000+q[0]*430),int(500-q[1]*430)),(int(1000+q[2]*430),int(500-q[3]*430)),(c,c,int(255*k/len(o))),4,cv2.LINE_AA)
    cv2.imwrite('../out/pj2.jpg',im)
