package space.vvvion.app;

import android.app.Activity;
import android.app.Dialog;
import android.net.Uri;
import android.os.Bundle;
import android.util.Log;
import android.widget.FrameLayout;

/** Debug builds only: shows the 4.0.5 screens on the CI device without an account. */
public final class UiTestHook extends Activity {
    private static final String STUB = "(function(){var H=document.documentElement,B=document.body||H.appendChild(document.createElement('body')),cover=false;"
        + "var vars={bg:'#0c0c0e',elev:'#141417',subtle:'#1c1c21',fg:'#f4f2ee',muted:'#b0ada6',faint:'#9a958c',line:'#2e2e34',accent:'#c4b5e8','accent-fg':'#1b1526',danger:'#e7a19c',ok:'#9dccb6'};for(var k in vars)H.style.setProperty('--'+k,vars[k]);"
        + "B.textContent='';B.style.cssText='margin:0;padding:80px 20px;background:#0c0c0e;color:#fff;font:18px sans-serif;min-height:100vh';"
        + "function add(to,tag,text){var e=document.createElement(tag);e.textContent=text;to.appendChild(e);if(tag=='button')e.style.cssText='font-size:18px;padding:14px';return e}"
        + "var s=add(B,'h2',''),t=add(B,'button','Touch me');t.addEventListener('click',function(){t.textContent='Touched'});"
        + "var d=add(B,'div','');d.hidden=true;d.style.cssText='position:fixed;inset:0;background:#234;padding:90px 20px';var w=add(d,'p',''),x=add(d,'button','Close panel');x.addEventListener('click',function(){cover=false;d.hidden=true;tell()});"
        // The way back as the site has it: the lowest layer goes from any section to the talk with the AI and says "done".
        + "window.__vvvionBackOwned=true;window.__vvvionHandleBack=function(){if(cover){cover=false;d.hidden=true;tell();return true}if((history.state||{}).vvNest){history.back();return true}if(new URLSearchParams(location.search).get('place')){history.pushState(null,'','/');tell();return true}return false};"
        + "var n=add(B,'button','Open news'),q=add(B,'button','Go deeper');n.addEventListener('click',function(){history.pushState(null,'','/?place=services&svc=calendar');tell()});q.addEventListener('click',function(){history.pushState({vvNest:'n1',vvNestPath:location.pathname+location.search},'');tell()});"
        + "function tell(){var u=new URLSearchParams(location.search),p=u.get('place'),v=u.get('svc'),work=location.pathname.slice(1);s.textContent=((history.state||{}).vvNest?'Deep ':'Page ')+(p||work||'home');"
        + "H.dataset.vvBars=JSON.stringify(p?{v:1,tabs:v?'':'circle',tab:p,title:'Title '+(v||p),head:true,back:v?'service':'home',unread:2,admin:true,over:true,low:v?null:12,cover:cover}:{v:1,tabs:'work',tab:work||'chat',title:'x',head:false,back:'',unread:0,low:12,cover:cover})}"
        + "addEventListener('popstate',tell);addEventListener('vv-native-act',function(e){var n=e.detail.name;if(n=='tab'){history.pushState(null,'','/?place='+e.detail.value);tell()}"
        + "else if(n=='back'){if(new URLSearchParams(location.search).get('svc'))history.replaceState(null,'','/?place=services');else history.pushState(null,'','/');tell()}else{cover=true;w.textContent='Panel '+n;d.hidden=false;tell()}});history.replaceState(null,'','/?place=feed');tell()})()";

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
                LeisureStore.onSite = true;
                android.webkit.CookieManager.getInstance().setCookie("https://vvvion.space", "__Host-grok-auth.session_token=stub.stub; Path=/; Secure");
                a.web.loadUrl("https://vvvion.space/api/ping");
                a.ui.postDelayed(() -> a.web.evaluateJavascript(STUB, null), 7_000);
            } else if ("banner".equals(op)) {
                java.util.Map<String, String> d = new java.util.HashMap<>();
                d.put("id", "msg:banner"); d.put("channel", "messages"); d.put("kind", "message"); d.put("title", "Аня"); d.put("body", "Во сколько встречаемся?"); d.put("url", "/messages/0f8fad5b-d9cb");
                Notices.receive(a, d, null, null);
            } else if ("notice".equals(op)) {
                NotifySpec s = new NotifySpec();
                s.id = "msg:test"; s.channel = "messages"; s.kind = "message"; s.title = "Аня"; s.body = "Привет! Во сколько встречаемся?";
                s.url = "/messages/0f8fad5b-d9cb"; s.reply = true; s.onlyWhenBackground = false;
                Log.i("VVAttach", "notice " + AppNotifier.show(a, s.normalize()));
            }
        }, 300);
    }
}
