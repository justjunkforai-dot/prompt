from s10 import *;import s10
class Shot(Shot):
    DUR=2.2;N=14
    def n(s,t):return 14
    def __call__(s,E,t):ft=E.ft;E.ft=ft+1.5;r=s.B(E,t+1.5);E.ft=ft;return r
def post(a,t):return srgb(tone(bloom(a,.06,.9),.80))
