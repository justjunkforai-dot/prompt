-dontobfuscate
# Called from C and from Python.
-keep class com.transformer.anyformat.core.Native { *; }
-keep class com.transformer.anyformat.core.Native$Watcher { *; }
-keep class com.transformer.anyformat.core.Host { *; }
-keep class com.chaquo.python.** { *; }
-dontwarn com.gemalto.jp2.**
-dontwarn org.bouncycastle.**
-dontwarn javax.**
-dontwarn java.awt.**
