-keepattributes Signature
-keepattributes *Annotation*

-keep class com.example.wuwidget.network.** { *; }
-keep class com.example.wuwidget.data.** { *; }
-keep class com.example.wuwidget.v2.DailyWidgetStateV2 { *; }
-keep class com.example.wuwidget.v2.CityItem { *; }
-keep class com.example.wuwidget.v2.ForecastViewModeV2 { *; }
-keep class com.example.wuwidget.v2.WidgetTheme { *; }
-keep class com.example.wuwidget.v2.TempUnit { *; }
-keep class com.example.wuwidget.v2.PressureUnit { *; }
-keep class com.example.wuwidget.v2.WindUnit { *; }

-keepclassmembers class * {
    @com.google.gson.annotations.SerializedName <fields>;
}

-dontwarn retrofit2.**
-keepattributes Exceptions,InnerClasses

-keep class * implements androidx.glance.appwidget.action.ActionCallback {
    public <init>();
}
