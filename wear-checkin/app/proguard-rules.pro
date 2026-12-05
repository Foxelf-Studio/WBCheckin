# Keep the embedded HTTP import server reachable by reflection-free code paths.
-keep class foxelf.workbuddy.checkin.** { *; }
-dontwarn org.jetbrains.annotations.**
