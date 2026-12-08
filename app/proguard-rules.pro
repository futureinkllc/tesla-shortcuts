# Conservative rules: only third-party libraries get shrunk.
# The app itself (incl. kotlinx.serialization serializers) is kept as-is.
-keep class com.futureink.teslashortcuts.** { *; }
# Protobuf-lite reads generated message fields reflectively.
-keep class * extends com.google.protobuf.GeneratedMessageLite { *; }
-keep class com.tesla.generated.** { *; }
-dontwarn com.google.protobuf.**
