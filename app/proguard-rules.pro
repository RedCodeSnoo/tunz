# NewPipeExtractor (+ Rhino pour le déchiffrement des signatures YouTube)
-keep class org.schabi.newpipe.extractor.** { *; }
-keep class org.mozilla.javascript.** { *; }
-keep class org.mozilla.classfile.** { *; }
-keep class com.grack.nanojson.** { *; }
-keep class com.google.protobuf.** { *; }
-dontwarn org.mozilla.javascript.**
-dontwarn org.mozilla.classfile.**
-dontwarn javax.script.**
-dontwarn java.beans.**
-dontwarn jdk.dynalink.**
-dontwarn org.jsoup.**
-dontwarn com.google.re2j.**

# youtubedl-android (Jackson pour lire la sortie JSON de yt-dlp)
-keep class com.yausername.** { *; }
-keep class com.fasterxml.jackson.** { *; }
-dontwarn com.fasterxml.jackson.**
-keepattributes *Annotation*, Signature, InnerClasses, EnclosingMethod
-dontwarn org.apache.commons.**
-keep class org.apache.commons.compress.** { *; }

# Modèles sérialisés de l'app
-keep class app.tunz.player.Playable { *; }
-keep class app.tunz.data.backup.** { *; }
