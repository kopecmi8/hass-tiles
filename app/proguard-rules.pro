# kotlinx.serialization: keep generated serializers of our model classes.
-keepattributes *Annotation*, InnerClasses
-dontnote kotlinx.serialization.**
-keepclassmembers @kotlinx.serialization.Serializable class io.github.kopecmi8.hasstiles.** {
    *** Companion;
    kotlinx.serialization.KSerializer serializer(...);
}
-keepclasseswithmembers class io.github.kopecmi8.hasstiles.** {
    kotlinx.serialization.KSerializer serializer(...);
}

# Glance creates widget tap handlers from their class name.
-keep class * implements androidx.glance.appwidget.action.ActionCallback { <init>(); }
