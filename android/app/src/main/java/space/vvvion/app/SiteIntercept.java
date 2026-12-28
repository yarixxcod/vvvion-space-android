package space.vvvion.app;

import android.content.Context;
import android.webkit.WebResourceRequest;
import android.webkit.WebResourceResponse;
import java.util.Map;

/**
 * One decision point for every static request of the site, from the page AND from the site's own service worker (which would otherwise
 * bypass the WebViewClient completely): bundled file first, then the disk cache, else the normal network. HTML, /api and anything
 * personalised are never touched. GET only, never with Authorization.
 */
final class SiteIntercept {
    private SiteIntercept() {}
    /** The cache of the live Activity (the service-worker client outlives Activities). */
    static volatile AssetCache cache;

    static WebResourceResponse handle(Context c, AssetCache ac, WebResourceRequest r) {
        try {
            if (r == null || !"GET".equals(r.getMethod()) || r.getUrl() == null) return null;
            Map<String, String> rh = r.getRequestHeaders();
            if (rh != null && (rh.containsKey("Authorization") || rh.containsKey("authorization"))) return null;
            String url = r.getUrl().toString();
            WebResourceResponse shared = Incoming.serve(c, url);
            if (shared != null) return shared;
            BundleIndex ix = BundledAssets.index(c);
            BundleIndex.Entry e = ix.lookup(url);
            if (e != null) {
                String range = rh == null ? null : (rh.get("Range") != null ? rh.get("Range") : rh.get("range"));
                boolean fresherCopy = e.kind.equals(BundleIndex.KIND_STATIC) && range == null && ac != null && ac.has(url);
                if (!fresherCopy) {
                    WebResourceResponse resp = BundledAssets.serve(c, e, range);
                    if (resp != null) {
                        Diag.count("bundledHit");
                        if (e.kind.equals(BundleIndex.KIND_STATIC) && ac != null) ac.warm(url);   // non-hashed: refresh from the site in the background
                        return resp;
                    }
                }
            } else if (AssetCache.classify(url) == 1) {
                Diag.count("bundleMiss");   // a content-hashed file the APK does not have: the site was redeployed since the bundle was made
            }
            return ac != null ? ac.get(r) : null;
        } catch (Throwable t) {
            return null;
        }
    }
}
