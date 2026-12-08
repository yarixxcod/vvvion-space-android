# The client uses explicit JSON contracts; it does not deserialize via reflection.
# Gomobile JNI entry points use the generated Java names.
-keep class io.nekohasekai.libbox.** { *; }
