# ---- 通用 ----
-dontwarn org.jetbrains.annotations.**

# Compose runtime 通过反射/方法句柄访问 @Composable，保留注解与元数据
-keep class androidx.compose.** { *; }
-dontwarn androidx.compose.**

# ---- Room ----
# Room 生成的实现类、Dao、Entity 通过反射实例化，必须保留
-keep class * extends androidx.room.RoomDatabase { <init>(); }
-keep @androidx.room.Entity class * { *; }
-keep @androidx.room.Dao interface * { *; }
-dontwarn androidx.room.paging.**

# ---- CameraX ----
-keep class androidx.camera.** { *; }
-dontwarn androidx.camera.**

# ---- pinyin4j（T9 拼音，纯反射调用）----
-keep class net.sourceforge.pinyin4j.** { *; }
-dontwarn net.sourceforge.pinyin4j.**
