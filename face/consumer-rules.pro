# ONNX Runtime: o código nativo (JNI) cria objetos e lê campos das classes `ai.onnxruntime` pelo NOME.
# É a exceção de JNI da regra de R8 estreito. O ML Kit e o CameraX já trazem as regras deles.
-keep class ai.onnxruntime.** { *; }
