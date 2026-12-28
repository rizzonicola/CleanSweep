# Project R8 rules — deliberately minimal.
# AndroidX (core/lifecycle/navigation/datastore/room), Coil, Media3 and
# Hilt ship consumer rules in their AARs; blanket -keep rules for those
# packages (previously here) disabled most shrinking while keeping all
# obfuscation risk. Only app-specific, justified keeps remain below.
# Verify with a release build + smoke test before shipping (see report).

-renamesourcefileattribute SourceFile
-obfuscationdictionary keywords.txt
# NOTE: -repackageclasses '' / -allowaccessmodification were removed:
# flattening packages can break ServiceLoader/reflection lookups
# (coroutines dispatchers, Room _Impl) for negligible size gain.

# --- Hilt (generated code) ---
# Hilt's consumer rules cover dagger.hilt internals. ViewModels are
# instantiated through generated factories referencing their @Inject
# constructors; keep those constructors reachable by name.
-keep @dagger.hilt.android.lifecycle.HiltViewModel class * {
    <init>(...);
}

# --- Room (generated code) ---
# Room.databaseBuilder locates CleanSweepDatabase_Impl reflectively by
# appending "_Impl" to the database class name, so both names must
# survive. Entities/DAOs are referenced from generated code directly
# and covered by Room consumer rules.
-keep class com.cleansweep.data.db.CleanSweepDatabase { *; }
-keep class com.cleansweep.data.db.CleanSweepDatabase_Impl { *; }

# --- Widget receiver ---
# Declared in the manifest (AAPT already keeps it); explicit keep so a
# manifest refactor cannot silently shrink the app-widget entry point.
-keep class com.cleansweep.widget.StorageInfoWidgetProvider { *; }

# --- WorkManager worker ---
# WorkManager persists the worker class name in its database and
# re-instantiates it by that name after process death / app upgrade;
# renaming it would orphan already-enqueued indexing work.
-keep class com.cleansweep.work.ProactiveIndexingWorker { *; }

# --- Parcelize ---
# CREATOR is looked up reflectively by the Parcel machinery.
-keep class * implements android.os.Parcelable {
    public static final android.os.Parcelable$Creator *;
}

# --- Persisted enum names ---
# PreferencesRepository stores enum names in DataStore and restores them
# with valueOf(name); renaming app enum constants would break every
# saved preference on upgrade.
-keep enum com.cleansweep.** { *; }

# --- Log stripping (release) ---
# The codebase logs absolute file paths and file lists. None of it may
# reach logcat in release builds, where it would leak via bug reports /
# adb. R8 removes these calls entirely; debug builds are unaffected.
-assumenosideeffects class android.util.Log {
    public static int v(...);
    public static int d(...);
    public static int i(...);
    public static int w(...);
    public static int e(...);
    public static int wtf(...);
}
-assumenosideeffects class java.lang.Throwable {
    public void printStackTrace();
    public void printStackTrace(java.io.PrintStream);
    public void printStackTrace(java.io.PrintWriter);
}
-assumenosideeffects class java.io.PrintStream {
    public void println(...);
    public void print(...);
}
