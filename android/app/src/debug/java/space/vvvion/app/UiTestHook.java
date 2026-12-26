package space.vvvion.app;

import android.app.Activity;
import android.app.Dialog;
import android.net.Uri;
import android.os.Bundle;
import android.util.Log;
import android.widget.FrameLayout;

/** Debug builds only: shows the 4.0.5 screens on the CI device without an account. */
public final class UiTestHook extends Activity {
    private static final String STUB = "<!doctype html><html><meta name=viewport content='width=device-width'><style>body{margin:0;padding:80px 20px;background:#0c0c0e;color:#fff;font:18px sans-serif}button{font-size:18px;padding:14px}#d{position:fixed;inset:0;background:#234;padding:90px 20px}</style>"
        + "<body><h2 id=s></h2><button onclick=\"this.textContent='Touched'\">Touch me</button><div id=d hidden role=dialog aria-modal=true><p id=w></p><button onclick='shut()'>Close panel</button></div><script>"
        + "var H=document.documentElement,cover=false;function tell(){var p=new URLSearchParams(location.search).get('place');var work=location.pathname.slice(1);"
        + "document.getElementById('s').textContent='Page '+(p||work||'home');"
        + "H.dataset.vvBars=JSON.stringify(p?{v:1,tabs:'circle',tab:p,title:'Title '+p,head:true,back:'home',unread:2,admin:true,over:true,low:12,cover:cover}:{v:1,tabs:'work',tab:work||'chat',title:'x',head:false,back:'',unread:0,low:12,cover:cover})}"
        + "function shut(){cover=false;document.getElementById('d').hidden=true;tell()}"
        + "addEventListener('popstate',tell);addEventListener('vv-native-act',function(e){var d=e.detail;if(d.name=='tab'){history.pushState(null,'','/?place='+d.value);tell()}"
        + "else if(d.name=='back'){history.pushState(null,'','/');tell()}else{cover=true;document.getElementById('w').textContent='Panel '+d.name;document.getElementById('d').hidden=false;tell()}});tell()</script></html>";

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        String op = String.valueOf(getIntent().getStringExtra("op"));
        MainActivity a = MainActivity.inst;
        finish();
        if (a == null) return;
        a.ui.postDelayed(() -> {
            if ("sheet".equals(op)) {
                new AttachSheet(a, true, true, true, new AttachSheet.Host() {
                    @Override public void picked(Uri[] uris) { Log.i("VVAttach", "picked " + uris.length); }
                    @Override public void cancelled() { Log.i("VVAttach", "cancelled"); }
                    @Override public void camera() { Log.i("VVAttach", "camera"); }
                    @Override public void gallery() { Log.i("VVAttach", "gallery"); }
                    @Override public void files() { Log.i("VVAttach", "files"); }
                    @Override public void allowMedia() { Log.i("VVAttach", "allow"); }
                }).show();
            } else if ("frame".equals(op)) {
                Dialog d = new Dialog(a, android.R.style.Theme_Black_NoTitleBar_Fullscreen);
                FrameLayout f = new FrameLayout(a);
                f.setBackgroundColor(0xFF6A7480);
                f.addView(new QrFrameView(a, true));
                d.setContentView(f);
                d.show();
            } else if ("stub".equals(op)) {
                // A tiny page in place of the site: it only speaks the protocol of the bars (src/lib/native-bars.ts of the site).
                android.webkit.CookieManager.getInstance().setCookie("https://vvvion.space", "__Host-grok-auth.session_token=stub.stub; Path=/; Secure");
                String home = "https://vvvion.space/?place=feed";
                a.web.loadDataWithBaseURL(home, STUB, "text/html", "utf-8", home);
            } else if ("notice".equals(op)) {
                NotifySpec s = new NotifySpec();
                s.id = "msg:test"; s.channel = "messages"; s.kind = "message"; s.title = "Аня"; s.body = "Привет! Во сколько встречаемся?";
                s.url = "/messages/0f8fad5b-d9cb"; s.reply = true; s.onlyWhenBackground = false;
                Log.i("VVAttach", "notice " + AppNotifier.show(a, s.normalize()));
            }
        }, 300);
    }
}
