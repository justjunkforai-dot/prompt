from s10 import *;import s10
class Shot(Shot):
    DUR=1.8;N=14
    def n(s,t):return 14
    def __call__(s,E,t):ft=E.ft;E.ft=ft+3.2;r=s.C(E,t+3.2);E.ft=ft;return r
def post(a,t):return srgb(tone(bloom(a,.12,.9),.80))
