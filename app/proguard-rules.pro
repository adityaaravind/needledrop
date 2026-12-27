# Spotify App Remote: its messages are read and written by Gson through reflection.
-keepattributes Signature,*Annotation*
-keep class com.spotify.protocol.types.** { *; }
-keep class * implements com.spotify.protocol.types.Item { *; }
-keep class com.spotify.protocol.mappers.gson.** { *; }
-keep class com.spotify.android.appremote.internal.*SpotifyLocator { *; }
# It can also use Jackson, which this app does not include.
-dontwarn com.fasterxml.jackson.**
-dontwarn com.spotify.base.annotations.**
-dontwarn javax.annotation.**
