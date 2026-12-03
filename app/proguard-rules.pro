# MVP: no custom rules yet.

# kotlinx.serialization: keep generated serializers reachable through the
# reflective serializer() lookups the runtime performs.
-keepattributes *Annotation*, InnerClasses
-dontnote kotlinx.serialization.**
-keepclassmembers class com.supernova.launcher.** {
    *** Companion;
}
-keepclasseswithmembers class com.supernova.launcher.** {
    kotlinx.serialization.KSerializer serializer(...);
}
-keep,includedescriptorclasses class com.supernova.launcher.**$$serializer { *; }

# DrawerSettleSpeed changes only the bundled sheet scroller's duration.
-keepclassmembers class com.google.android.material.bottomsheet.BottomSheetBehavior {
    androidx.customview.widget.ViewDragHelper viewDragHelper;
}
-keepclassmembers class androidx.customview.widget.ViewDragHelper {
    android.widget.OverScroller mScroller;
    android.view.animation.Interpolator mInterpolator;
}
