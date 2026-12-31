// The part of the JDK's headers that's different on Windows, so that a Linux JDK is enough to build for it.
#ifndef TRANSFORMER_JNI_MD_H
#define TRANSFORMER_JNI_MD_H
#define JNIEXPORT __declspec(dllexport)
#define JNIIMPORT __declspec(dllimport)
#define JNICALL __stdcall
typedef int jint;
typedef long long jlong;
typedef signed char jbyte;
#endif
