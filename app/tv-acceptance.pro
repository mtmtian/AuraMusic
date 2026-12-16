# This local build uses only the dedicated numeric/enum Log.println channel.
# Do not print normal application debug messages or throwable details.
-assumenosideeffects class android.util.Log {
    public static int v(...) return 0;
    public static int d(...) return 0;
    public static int i(...) return 0;
    public static int w(...) return 0;
    public static int e(...) return 0;
}
