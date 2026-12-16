# TV builds only (the tv product flavor). Phone builds do not use this file.
#
# NewPipeExtractor runs the player's signature and throttling functions in Rhino
# (org.mozilla:rhino). Rhino loads its own classes by name (VMBridge_jdk18, Interpreter,
# regexp.RegExpImpl, the lazily loaded built-ins) and finds script-visible members by reflection,
# so R8 cannot see those uses. Without this rule R8 removes VMBridge_jdk18, and the first
# Context.enter() throws ExceptionInInitializerError, then NoClassDefFoundError on every later call.
#
# Left out on purpose, both unusable on Android:
#   optimizer.**  the JVM bytecode compiler. NewPipeExtractor always uses interpreted mode and
#                 Rhino falls back to the interpreter when Codegen is absent.
#   engine.**     the javax.script (JSR-223) adapter. javax.script does not exist on Android.
-keep class !org.mozilla.javascript.optimizer.**,!org.mozilla.javascript.engine.**,org.mozilla.javascript.** { *; }

# The only classes the kept code references that android.jar (API 36) lacks. One lambda in
# JavaToJSONConverters uses all five (the optional bean converter), never on the NewPipe path.
-dontwarn java.beans.BeanDescriptor
-dontwarn java.beans.BeanInfo
-dontwarn java.beans.IntrospectionException
-dontwarn java.beans.Introspector
-dontwarn java.beans.PropertyDescriptor
