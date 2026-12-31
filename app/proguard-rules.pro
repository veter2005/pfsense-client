# Retrofit, OkHttp и kotlinx.serialization поставляют свои правила R8; здесь страховка для моделей API.
-keep,includedescriptorclasses class cc.vmukha.pfsense.data.pfrest.**$$serializer { *; }
-keepclassmembers class cc.vmukha.pfsense.data.pfrest.** {
    *** Companion;
    kotlinx.serialization.KSerializer serializer(...);
}
-keep interface cc.vmukha.pfsense.data.pfrest.PfRestApi { *; }
-keepattributes Signature, InnerClasses, EnclosingMethod, RuntimeVisibleAnnotations, AnnotationDefault
-keep,allowobfuscation,allowshrinking class kotlin.coroutines.Continuation
-keep,allowobfuscation,allowshrinking class retrofit2.Response
