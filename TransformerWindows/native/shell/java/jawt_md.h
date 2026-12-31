// As jni_md.h, for windows made by Java.
#pragma once
#include <windows.h>
#include "jawt.h"
typedef struct jawt_Win32DrawingSurfaceInfo {
    union { HWND hwnd; HBITMAP hbitmap; void *pbits; };
    HDC hdc;
    HPALETTE hpalette;
} JAWT_Win32DrawingSurfaceInfo;
