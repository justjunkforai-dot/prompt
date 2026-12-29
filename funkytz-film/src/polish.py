"""small print clean-ups shared by the garment shots"""
from eng import *
def goldfix(E):
    """the battle artwork carries a faint stray scrap in its top-left corner: drop it"""
    a=cv2.cvtColor(cv2.imread(f'{T}/p_gold.png',-1),cv2.COLOR_BGRA2RGBA);a[:115,:70,3]=0;a[...,3][a[...,3]<10]=0;a[...,:3][a[...,3]<3]=0;E.tex('p_gold',a,wrap=False)
