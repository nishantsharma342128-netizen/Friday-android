# JARVIS: no reflection used. Keep service/receiver names (manifest keeps them anyway).
-keep class com.nishant.jarvis.JarvisAccessibilityService { *; }

# v1.1: methods called from viewer3d.html
-keepclassmembers class com.nishant.jarvis.Model3DActivity$Bridge {
    @android.webkit.JavascriptInterface <methods>;
}
-keepattributes JavascriptInterface

# v1.7: keep exception class names so the export report says "VideoFrameProcessingException", not "e0"
-keepnames class * extends java.lang.Throwable
-keepnames class androidx.media3.** extends java.lang.Throwable

# v1.13: EDITH preview error channel (window.onerror → EdithBridge.err)
-keepclassmembers class com.nishant.jarvis.EdithBridge {
    @android.webkit.JavascriptInterface <methods>;
}

# v1.15: 3D Scene Studio bridge (scene3d.html → JarvisScene.*)
-keepclassmembers class com.nishant.jarvis.SceneActivity$Bridge {
    @android.webkit.JavascriptInterface <methods>;
}

# v1.22: EDITH AI web-app preview bridge (ai.js → JarvisAI.ask / available)
-keepclassmembers class com.nishant.jarvis.EdithAiBridge {
    @android.webkit.JavascriptInterface <methods>;
}

# v1.25: JARVIS Music YouTube fallback player (jmusic/player.html → JMusic.*)
-keepclassmembers class com.nishant.jarvis.MusicBridge {
    @android.webkit.JavascriptInterface <methods>;
}
-keep class com.nishant.jarvis.MusicBridge { *; }

# v1.26: NewPipeExtractor (music resolver) — Rhino runs YouTube's player JS via reflection
-keep class org.schabi.newpipe.extractor.** { *; }
-keep class org.mozilla.javascript.** { *; }
-keep class org.mozilla.classfile.ClassFileWriter
-dontwarn org.mozilla.javascript.**
-dontwarn javax.script.**
-dontwarn java.beans.**
-dontwarn jdk.dynalink.**
-dontwarn org.slf4j.**
-dontwarn com.google.re2j.**
-dontwarn javax.annotation.**
-dontwarn edu.umd.cs.findbugs.annotations.**

# v1.26: Orbital Radar (radar/radar.html → JRadar.*) and EDITH Designer (designer/designer.html → JDesign.*) bridges
-keepclassmembers class com.nishant.jarvis.RadarBridge {
    @android.webkit.JavascriptInterface <methods>;
}
-keep class com.nishant.jarvis.RadarBridge { *; }
-keepclassmembers class com.nishant.jarvis.DesignBridge {
    @android.webkit.JavascriptInterface <methods>;
}
-keep class com.nishant.jarvis.DesignBridge { *; }

# v1.30: PDF se baat — PDFBox-Android (text extraction; glyph lists/fonts load by name from its own resources)
-keep class com.tom_roush.pdfbox.** { *; }
-keep class com.tom_roush.fontbox.** { *; }
-keep class com.tom_roush.harmony.** { *; }
-dontwarn com.gemalto.jp2.**
-dontwarn com.tom_roush.pdfbox.filter.JPXFilter

# v1.30: JARVIS Browser agent + Code Studio + publish bridges
-keepclassmembers class com.nishant.jarvis.BrowserBridge {
    @android.webkit.JavascriptInterface <methods>;
}
-keep class com.nishant.jarvis.BrowserBridge { *; }
-keepclassmembers class com.nishant.jarvis.CodeRunBridge {
    @android.webkit.JavascriptInterface <methods>;
}
-keep class com.nishant.jarvis.CodeRunBridge { *; }

# v1.47: JARVIS Earth map bridge (earth/earth.js → JEarth.*)
-keepclassmembers class com.nishant.jarvis.EarthBridge {
    @android.webkit.JavascriptInterface <methods>;
}

# v1.49: TFLite runtime (offline "Hey JARVIS") — JNI looks classes up by name
-keep class org.tensorflow.lite.** { *; }
-dontwarn org.tensorflow.lite.**
