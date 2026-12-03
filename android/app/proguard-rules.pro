# 保留 kotlinx.serialization 生成的序列化器
-keepclassmembers class **$$serializer { *; }
-keepclasseswithmembers class * {
    kotlinx.serialization.KSerializer serializer(...);
}
-dontwarn org.jetbrains.annotations.**
