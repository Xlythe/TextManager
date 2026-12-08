# WorkManager 2.9 keeps InputMerger subclasses but not their constructors, and R8's full mode, the
# default since AGP 8, then removes the constructors. WorkManager creates the input merger by
# reflection, so in a minified app every queued send and MMS download would fail. WorkManager 2.10
# ships this rule itself, but it needs minSdk 21 and this library supports 14.
-keepclassmembers class * extends androidx.work.InputMerger {
    public <init>();
}
