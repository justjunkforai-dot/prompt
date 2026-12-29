import gzip,struct,json,numpy as np
S='/tmp/claude-0/s/605899061506/scratchpad'
def load(name):
    b=gzip.open(f'{S}/assets/{name}.fz').read();n=struct.unpack('<I',b[:4])[0];r=json.loads(b[4:4+n]);o=4+n
    T={'Uint16Array':'<u2','Int16Array':'<i2','Int8Array':'i1','Uint8Array':'u1','Uint32Array':'<u4','Float32Array':'<f4'}
    P={k:np.frombuffer(b,dtype=T[t],count=c,offset=o+s).copy() for k,(t,s,c) in r['parts'].items()}
    return r,P
