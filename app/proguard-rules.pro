# kotlinx.serialization : les sérialiseurs générés sont retrouvés par réflexion sur le Companion.
-keepattributes *Annotation*, InnerClasses
-dontnote kotlinx.serialization.**
-keepclassmembers class com.ddc.wear.translate.** {
    *** Companion;
}
-keepclasseswithmembers class com.ddc.wear.translate.** {
    kotlinx.serialization.KSerializer serializer(...);
}
-keep,includedescriptorclasses class com.ddc.wear.translate.**$$serializer { *; }

# OkHttp : dépendances optionnelles absentes sur Android.
-dontwarn org.conscrypt.**
-dontwarn org.bouncycastle.**
-dontwarn org.openjsse.**
-dontwarn okhttp3.internal.platform.**

# ML Kit (traduction hors connexion) : ses composants sont créés par réflexion, avec leur
# constructeur sans argument ; sans cette règle R8 le retire et plus aucun modèle ne se charge.
-keep class * implements com.google.firebase.components.ComponentRegistrar { <init>(); }

# Kuromoji (romanisation du japonais) : le dictionnaire est une ressource Java lue à côté des
# classes qui le chargent ; elles gardent donc leur nom et leur paquet.
-keep class com.atilika.kuromoji.** { *; }
