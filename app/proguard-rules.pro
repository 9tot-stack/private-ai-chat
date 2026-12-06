# JNI: native code calls LlamaCpp$PieceCallback.onPiece by name.
-keep class com.privateai.chat.llm.LlamaCpp { native <methods>; }
-keep interface com.privateai.chat.llm.LlamaCpp$PieceCallback { *; }
-keep class * implements com.privateai.chat.llm.LlamaCpp$PieceCallback { *; }
# kotlinx.serialization
-keepattributes *Annotation*, InnerClasses
-keepclassmembers @kotlinx.serialization.Serializable class ** { *** Companion; *** serializer(...); }
