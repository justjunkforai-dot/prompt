from s09 import *;from s09 import post as _p
class Shot(Shot):
    DUR=1.5
    def __call__(s,E,t):ft=E.ft;E.ft=ft+8.;r=s.yours(E,t+4.);E.ft=ft;return r
