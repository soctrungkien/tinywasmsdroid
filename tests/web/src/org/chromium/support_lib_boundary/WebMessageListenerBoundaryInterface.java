package org.chromium.support_lib_boundary;

/** As the library androidx.webkit has it in an app: the WebView of the device looks for it there by this name. */
public interface WebMessageListenerBoundaryInterface {
    void onPostMessage(android.webkit.WebView view, java.lang.reflect.InvocationHandler message, android.net.Uri origin, boolean top, java.lang.reflect.InvocationHandler back);
    String[] getSupportedFeatures();
}
