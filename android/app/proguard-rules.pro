# Popo keep rules
-keep class com.popo.chat.data.** { *; }
-keepclassmembers class * { @androidx.room.* <fields>; }
