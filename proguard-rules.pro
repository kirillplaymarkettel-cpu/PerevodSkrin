# ==============================================================================
# AvitoHunter Release R8 / ProGuard Rules (v1.3)
# ==============================================================================

-keepattributes SourceFile,LineNumberTable,*Annotation*,Signature,InnerClasses,EnclosingMethod,RuntimeVisibleAnnotations
-renamesourcefileattribute SourceFile

# 1. Android Components: Application, Activity, Services (Monitor + Accessibility)
-keep public class com.avitohunter.app.AvitoHunterApp
-keep public class com.avitohunter.app.MainActivity
-keep public class com.avitohunter.app.service.MonitorForegroundService { *; }
-keep public class com.avitohunter.app.service.AvitoAssistService { *; }
-keep class * extends android.accessibilityservice.AccessibilityService { *; }
-keep class * extends android.app.Service { *; }

# 2. Room Database, Entities, DAOs and Generated Implementations
-keep class * extends androidx.room.RoomDatabase
-keep @androidx.room.Entity class * { *; }
-keep @androidx.room.Dao interface * { *; }
-keep class com.avitohunter.app.data.db.** { *; }
-dontwarn androidx.room.paging.**

# 3. Kotlinx Serialization (JSON Backup DTOs & Enums)
-keepattributes RuntimeVisibleAnnotations,AnnotationDefault
-keepclassmembers class kotlinx.serialization.json.** {
    *** Companion;
}
-keepclasseswithmembers class kotlinx.serialization.json.** {
    kotlinx.serialization.KSerializer serializer(...);
}
-keep,includedescriptorclasses class com.avitohunter.app.domain.model.**$$serializer { *; }
-keepclassmembers class com.avitohunter.app.domain.model.** {
    *** Companion;
}
-keepclasseswithmembers class com.avitohunter.app.domain.model.** {
    kotlinx.serialization.KSerializer serializer(...);
}
-keep @kotlinx.serialization.Serializable class com.avitohunter.app.domain.model.** { *; }
-keep,includedescriptorclasses class com.avitohunter.app.domain.logic.**$$serializer { *; }
-keepclassmembers class com.avitohunter.app.domain.logic.** {
    *** Companion;
}
-keepclasseswithmembers class com.avitohunter.app.domain.logic.** {
    kotlinx.serialization.KSerializer serializer(...);
}
-keep @kotlinx.serialization.Serializable class com.avitohunter.app.domain.logic.** { *; }
-keepclassmembers enum com.avitohunter.app.domain.model.** {
    public static **[] values();
    public static ** valueOf(java.lang.String);
}

# 4. WebView JavascriptInterface (Mode 2)
-keepclassmembers class * {
    @android.webkit.JavascriptInterface <methods>;
}
-keep class com.avitohunter.app.ui.webview.** {
    @android.webkit.JavascriptInterface <methods>;
}

# 5. OkHttp 4 & Okio
-dontwarn okhttp3.**
-dontwarn okio.**
-dontwarn javax.annotation.**
-dontwarn org.conscrypt.**
-dontwarn org.bouncycastle.**
-dontwarn org.openjsse.**
-keepnames class okhttp3.internal.publicsuffix.PublicSuffixDatabase

# 6. Jsoup HTML Parser
-keep class org.jsoup.nodes.** { *; }
-keep class org.jsoup.select.** { *; }
-keep class org.jsoup.parser.** { *; }
-dontwarn org.jsoup.**
-dontwarn org.jspecify.**

# 7. AndroidX DataStore Preferences & Coroutines
-keep class androidx.datastore.preferences.protobuf.** { *; }
-keepnames class kotlinx.coroutines.internal.MainDispatcherFactory {}
-keepnames class kotlinx.coroutines.CoroutineExceptionHandler {}
-keepclassmembers class kotlinx.coroutines.** {
    volatile <fields>;
}

# 8. Удаление отладочных логов Log.d / Log.v в Release-сборке
-assumenosideeffects class android.util.Log {
    public static int v(...);
    public static int d(...);
}

# 9. Coil Image Loader
-dontwarn coil.**
-keep class coil.** { *; }
