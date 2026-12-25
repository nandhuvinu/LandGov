-keepattributes *Annotation*,Signature,InnerClasses,EnclosingMethod
-keep class com.landgov.app.data.model.** { *; }
-keep class com.google.firebase.firestore.** { *; }
-keepclassmembers class * {
    @com.google.firebase.firestore.PropertyName <methods>;
    @com.google.firebase.firestore.PropertyName <fields>;
}
-dontwarn org.maplibre.android.**
