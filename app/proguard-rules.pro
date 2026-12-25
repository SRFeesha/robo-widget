# Add project specific ProGuard rules here.
-dontwarn org.eclipse.paho.**
-keep class org.eclipse.paho.** { *; }

# Glance creates tap actions by class name, so R8 can't see that their constructors are used.
# Without this, every key on the widget does nothing in a release build.
-keep class * extends androidx.glance.appwidget.action.ActionCallback { <init>(); }
