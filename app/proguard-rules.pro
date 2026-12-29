# JNI creates these by binary name and calls constructors directly.
-keep class com.yourorg.appname.core.lyrics.RawWhisperSegment { <init>(...); }
-keep class com.yourorg.appname.core.lyrics.RawWhisperToken { <init>(...); }
-keepclassmembers class * implements com.yourorg.appname.core.lyrics.WhisperCallback {
    void onProgress(int);
    void onSegment(com.yourorg.appname.core.lyrics.RawWhisperSegment);
}
