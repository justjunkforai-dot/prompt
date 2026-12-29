from s12 import *;from s12 import post as _p
class Shot(Shot):
    DUR=1.5;CUTS=();SHJ=.014   # goes on where s12 ends (local 8.0): no cuts here, same soft shadows
    def __call__(s,E,t):ft=E.ft;E.ft=ft+8.;r=s.many(E,t+8.);E.ft=ft;return r
def post(a,t):return _p(a,8.+t)
