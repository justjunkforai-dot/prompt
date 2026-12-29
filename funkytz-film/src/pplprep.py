"""build every people texture once, before four render processes ask for them"""
import ppl,numpy as np,os,sys
fs=sorted({q[1] for q in ppl.SOLO}|{q[1] for q in ppl.FAST}|{q[0] for q in ppl.CROWD}|{'human-after-all_0','dealer_0','king-stay-focused_0','saragarhi-1897_0','balance_0','too-cute-panda_0'})
for f in fs:a=ppl.cutimg(f);np.savez(ppl.T+f'/ppl_{f}.npz',a=a);print(f,a.shape,flush=True)
