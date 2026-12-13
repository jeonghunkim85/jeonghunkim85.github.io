# WebView 자바스크립트 인터페이스는 이름이 그대로 노출되어야 한다.
-keepclassmembers class io.github.jeonghunkim85.pokeroutine.AndroidBridge {
    public *;
}
-keepattributes JavascriptInterface
