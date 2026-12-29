"""the loose thread of the ending: one smooth S from the last letter of the address into the top edge of the chat bubble"""
import numpy as np
from scipy.interpolate import CubicSpline
def curve(a,b):
    """a = last stitch, b = first point of the bubble's cord. returns (loose part, link part) as 2-D points; tangents match at the split"""
    P=np.array([a,a+[.36,-.06],a+[.64,-.27],a+[.71,-.56],a+[.78,-.84],b+[.33,.40],b+[.41,.15],b+[.20,.0],b]);d=np.concatenate([[0],np.cumsum(np.sqrt(np.linalg.norm(np.diff(P,axis=0),axis=1)))]);c=CubicSpline(d,P,bc_type=((2,(0,0)),(1,np.array([-1.2,0.]))));k=d[4]
    def even(u0,u1,n):
        q=c(np.linspace(u0,u1,600));l=np.concatenate([[0],np.cumsum(np.linalg.norm(np.diff(q,axis=0),axis=1))]);s=np.linspace(0,l[-1],n);return np.stack([np.interp(s,l,q[:,0]),np.interp(s,l,q[:,1])],1)
    return even(d[0],k,240),even(k,d[-1],60)
