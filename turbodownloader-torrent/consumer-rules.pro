# Consumer rules of turbodownloader-torrent.
#
# libtorrent4j calls back from native code into its SWIG classes (directors and the JNI glue),
# so they must keep their names. The rule only applies when the app really uses TurboTorrent,
# so apps that get this module transitively without using it keep nothing extra.
-if class com.rarestardev.turbodownloader.torrent.TurboTorrent
-keep class org.libtorrent4j.swig.** { *; }

# libtorrent4j references optional desktop-only classes.
-dontwarn org.libtorrent4j.**
