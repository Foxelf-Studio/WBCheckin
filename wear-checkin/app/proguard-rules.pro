# 保留规则尽量少：项目没有反射（JSON 走 org.json，UI 全是 Compose），
# 让 R8 把没用到的东西都裁掉。
-dontwarn org.jetbrains.annotations.**
-dontwarn javax.annotation.**

# OkHttp / Okio 自带 consumer rules，这里只补上平台相关的告警抑制
-dontwarn okhttp3.internal.platform.**
-dontwarn org.conscrypt.**
-dontwarn org.bouncycastle.**
-dontwarn org.openjsse.**
