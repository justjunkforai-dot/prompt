from eng import *;import sk,skia
# stripes: groovy concentric outlines of a word, shared with the tee in the next shot
STRIPE='''uniform sampler2D uSDF;
vec3 pal(float i){i=mod(i,5.);return i<1.?vec3(1.,.089,.007):i<2.?vec3(.879,.823,.701):i<3.?vec3(.007,.392,.462):i<4.?vec3(.27,.007,.03):vec3(.871,.376,.042);}
vec3 stripes(vec2 q,float T,float amp,float px){ // q: screen heights, centre 0
 vec2 w=q+amp*vec2(sin(q.y*5.+T*5.)*.045+sin(q.y*11.-T*7.)*.012,sin(q.x*4.2-T*4.)*.055+cos(q.x*9.+T*6.)*.014);
 float d=(texture(uSDF,vec2(w.x*.25+.5,.5-w.y*.25)).r)*.8; // distance outside word in heights, (negative inside)
 float s=.058;float k=d/s-T*2.;float i=floor(k),f=fract(k);float e=px/s*1.2;vec3 c=mix(pal(-i+40.),pal(-i+39.),smoothstep(1.-e,1.,f));
 c*=1.-.10*smoothstep(.0,.16,1.-f)*0.;
 vec3 ink=vec3(.0040,.0034,.003);c=mix(ink,c,smoothstep(-px,px,d));return c;}'''
def sdf(word='FUNK'):
    f=f'{T}/sdf_{word}.npy'
    if os.path.exists(f):return np.load(f)
    N=2048;s=sk.Surf(N,N);s.c.clear(0xFF000000);p=sk.text_path('dela',word,100,0,0,track=-1);b=p.computeTightBounds();k=(1.42/4*N)/b.width();hh=.62/4*N/b.height()  # word fills 1.42 x .62 screen heights; canvas is 4 heights
    m=skia.Matrix();m.setRectToRect(b,skia.Rect.MakeXYWH(N/2-1.42/8*N,N/2-.62/8*N,1.42/4*N,.62/4*N),skia.Matrix.kFill_ScaleToFit);p.transform(m);s.c.drawPath(p,sk.P((1,1,1)));m=(s.np()[...,0]>127).astype('u1')
    d=(cv2.distanceTransform(1-m,cv2.DIST_L2,5)-cv2.distanceTransform(m,cv2.DIST_L2,5))/N*4;d=cv2.GaussianBlur(d.astype('f4'),(0,0),1.6);a=np.dstack([d/.8]*4).astype('f2');np.save(f,a);return a
class Shot:
    DUR=4.;SHADOWS=False;N=36;ENV='studio';SHUT=.30;CUTS=[1.,1.25,1.5,1.75,2.]
    def __init__(s,E):
        E.tex('sdf',sdf(),mip=False,wrap=False);s.S=sk.Surf(E.W,E.H);v=FSQ;s.p=E.ctx.program(vertex_shader=v,fragment_shader='#version 330\nin vec2 v;out vec4 o;uniform float T,amp,asp,px,zoom,rot;'+STRIPE+'void main(){vec2 q=(v-.5)*vec2(asp,1.);float c=cos(rot),s=sin(rot);q=mat2(c,-s,s,c)*q*zoom;o=vec4(stripes(q,T,amp,px*zoom),1);}');s.va=E.ctx.vertex_array(s.p,[])
    def wear(s,c,t):
        W,H=s.S.W,s.S.H;rows=4;beat=int(t/.25);inv=False;c.clear(sk.col(CREAM));bl=sk.P(BLACK)
        # elastic grid: a bulge travels across the letters and rows
        px=keys(t,[(0,0.),(.25,3.),(.5,1.),(.75,2.2),(1.,3.4)]);py=keys(t,[(0,3.2),(.25,.4),(.5,2.6),(.75,.2),(1.,1.6)]);k=ss(0,.12,t)
        a=np.array([.34+2.6*math.exp(-((i-px)/.62)**2)*k for i in range(4)]);a/=a.sum();b=np.array([.30+2.4*math.exp(-((j-py)/.6)**2)*k for j in range(rows)]);b/=b.sum()
        g=H*.016;Y=g
        for j in range(rows):
            h=b[j]*(H-g*(rows+1));X=g
            for i,ch in enumerate('WEAR'):
                w=a[i]*(W-g*5);hot=(i==int(round(float(px)))) and (j==int(round(float(py))));sk.cell(c,'archivoblack',ch,X,Y,w,h,sk.P(ORANGE) if hot else bl);X+=w+g
            Y+=h+g
    def your(s,c,t):
        W,H=s.S.W,s.S.H;t2=t-1.;cx=keys(t2,[(0,.5),(.08,.5),(.25,.74),(.33,.74),(.5,.22),(.58,.22),(.75,.66),(.83,.66),(1.,.5)],lambda u:eo(u,4));cy=keys(t2,[(0,.5),(.08,.5),(.25,.28),(.33,.28),(.5,.70),(.58,.70),(.75,.76),(.83,.76),(1.,.5)],lambda u:eo(u,4))
        X,Y=cx*W,cy*H;cells=[(0,0,X,Y),(X,0,W-X,Y),(0,Y,X,H-Y),(X,Y,W-X,H-Y)];sh=int(t2/.25);BG=[TEAL,ORANGE,MAROON,CREAM];FG=[CREAM,BLACK,GOLD,BLACK]
        for i,(x,y,w,h) in enumerate(cells):
            q=(i+sh)%4;c.drawRect(skia.Rect.MakeXYWH(x,y,w+1,h+1),sk.P(BG[q]));m=min(w,h)*.10+H*.008;sk.cell(c,'dela','YOUR'[i],x+m,y+m,w-2*m,h-2*m,sk.P(FG[q]))
    def __call__(s,E,t):
        def f(E,VP):
            E.ctx.disable(moderngl.DEPTH_TEST)
            if t<2.:
                c=s.S.c;c.save();(s.wear if t<1. else s.your)(c,t);c.restore();E.tex('s4',s.S.np(),mip=False);p,va=blit(E);E.texs['s4'].use(0);p['t']=0;va.render(vertices=3)
            else:
                T0=t-2.;kick=sum(math.exp(-(t-b)*9) for b in (2.,2.5,3.,3.5) if t>=b);E.texs['sdf'].use(0);E.setu(s.p,dict(uSDF=0,T=T0,amp=.35+.65*ss(0,1.5,T0),asp=E.W/E.H,px=1.2/E.H,zoom=1.-.10*kick+mix(-.62,0,expo(T0/.45)),rot=.10*math.sin(T0*3.1)*ss(0.,.8,T0)*(1-ss(3.4,4.,t))));s.va.render(vertices=3)
            E.ctx.enable(moderngl.DEPTH_TEST)
        E.defaults();E.cam((0,0,1),(0,0,0));E.under=f
def blit(E):
    if 'blit' not in E.progs:p=E.ctx.program(vertex_shader=FSQ,fragment_shader='#version 330\nin vec2 v;out vec4 o;uniform sampler2D t;void main(){o=texture(t,vec2(v.x,1.-v.y));}');E.progs['blit']=(p,E.ctx.vertex_array(p,[]))
    return E.progs['blit']
def post(a,t):return srgb(a)
