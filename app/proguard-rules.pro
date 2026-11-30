# TDLib talks to its Kotlin classes from native code by name, so none of them may be renamed or removed.
-keep class dev.g000sha256.tdl.** { *; }
-keepclassmembers class dev.g000sha256.tdl.** { *; }
-dontwarn dev.g000sha256.tdl.**

# Keep Relay's class names, so the wildcard rules in baseline-prof.txt still match after R8.
# Code is still shrunk and optimised; only renaming is skipped.
-keepnames class com.dote.relay.** { *; }

# The playback service is started by the system and the data source is created by name.
-keep class com.dote.relay.player.PlaybackService { *; }
