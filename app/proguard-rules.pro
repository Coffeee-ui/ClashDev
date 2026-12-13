# Keep JNI bridge entrypoints and reflection-free NativeEngine surface
-keep class dev.clashdev.game.engine.NativeEngine {
    <init>(...);
    native <methods>;
}

# Keep kotlinx.serialization generated serializers and serializable DTOs
-keepattributes *Annotation*, InnerClasses
-dontnote kotlinx.serialization.SerializationKt
-keep,includedescriptorclasses class dev.clashdev.game.**$$serializer { *; }
-keepclassmembers class dev.clashdev.game.** {
    *** Companion;
}
-keepclasseswithmembers class dev.clashdev.game.** {
    kotlinx.serialization.KSerializer serializer(...);
}
