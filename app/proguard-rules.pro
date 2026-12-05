# Métodos chamados pela ponte JNI
-keep class com.phononpt.tts.engine.NativeEngine { *; }
-keep interface com.phononpt.tts.engine.NativeEngine$AudioSink { *; }
-keep class * implements com.phononpt.tts.engine.NativeEngine$AudioSink { *; }
