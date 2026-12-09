# R8 rules for Bubble (1.48). Libraries (AdMob, UMP, Play Billing, Play
# review/update, install referrer) bring their own rules.

# The web pages call these by name: BrawlZoneTab (WebTabs.Bridge) and
# BrawlZoneApp (BubbleService.AppBridge). WebView finds them by reflection
# and only exposes methods that still carry the annotation at runtime.
-keepclassmembers class net.brawlzone.bubble.** {
    @android.webkit.JavascriptInterface <methods>;
}
-keepattributes *Annotation*

# Real line numbers in Play's crash reports (it reads the mapping from the bundle).
-keepattributes SourceFile,LineNumberTable
-renamesourcefileattribute SourceFile
