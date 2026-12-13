# Le pont JS est expose a la WebView via addJavascriptInterface :
# on conserve la classe et toutes ses methodes annotees @JavascriptInterface.
-keepattributes JavascriptInterface
-keep class fr.volley.scorer.Bridge {
    @android.webkit.JavascriptInterface <methods>;
}
