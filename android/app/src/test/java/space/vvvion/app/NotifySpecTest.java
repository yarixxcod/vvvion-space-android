package space.vvvion.app;

import java.util.HashMap;
import java.util.Map;
import org.json.JSONObject;
import org.junit.Test;
import static org.junit.Assert.*;

public class NotifySpecTest {
    private static NotifySpec j(String json) throws Exception { return NotifySpec.fromJson(new JSONObject(json)); }

    @Test public void currentSitePayloadKeepsWorkingAndGetsABetterTitle() throws Exception {
        NotifySpec s = j("{\"id\":\"ai:abc:def\",\"channel\":\"ai\",\"title\":\"Ernie-5.5-flash\",\"body\":\"Ответ готов\",\"url\":\"/?chat=abc\"}");
        assertEquals("ai_ready", s.kind);
        assertEquals("Ответ готов · Ernie-5.5-flash", s.displayTitle());
        assertEquals("Нажмите, чтобы прочитать ответ", s.displayText());
        assertEquals("placeholder is never copied", "", s.copyText());
        assertEquals("/?chat=abc", s.url);
        assertTrue(s.onlyWhenBackground);
    }

    @Test public void previewBecomesTextBigTextAndCopyText() throws Exception {
        NotifySpec s = j("{\"id\":\"x\",\"channel\":\"ai\",\"title\":\"Моя тема\",\"model\":\"Ernie-5.5-flash\",\"body\":\"Ответ готов\",\"preview\":\"Строка 1\\n\\n\\n\\nСтрока 2 с длинным текстом\",\"chat\":\"Моя тема\",\"ts\":1760000000000}");
        assertEquals("Ответ готов · Ernie-5.5-flash", s.displayTitle());
        assertEquals("Строка 1 Строка 2 с длинным текстом", s.displayText());
        assertEquals("Строка 1\n\nСтрока 2 с длинным текстом", s.displayBig());
        assertEquals(s.displayBig(), s.copyText());
        assertEquals("Моя тема", s.subText());
        assertEquals(1760000000000L, s.whenMs);
        assertEquals("vv.group.ai", s.groupKey());
    }

    @Test public void otherChannelsKeepTheirOwnTitleAndBody() throws Exception {
        NotifySpec m = j("{\"id\":\"msg:r1\",\"channel\":\"messages\",\"title\":\"Анна\",\"body\":\"Привет!\",\"url\":\"/messages/r1\"}");
        assertEquals("message", m.kind); assertEquals("Анна", m.displayTitle()); assertEquals("Привет!", m.displayText());
        NotifySpec f = j("{\"id\":\"f\",\"channel\":\"ai\",\"title\":\"Не удалось получить ответ\",\"body\":\"Попробуйте ещё раз или выберите другую модель\"}");
        assertEquals("ai", f.channel); assertEquals("Не удалось получить ответ", f.displayTitle());
        NotifySpec u = j("{\"id\":\"u\",\"channel\":\"nonsense\",\"title\":\"T\",\"body\":\"B\"}");
        assertEquals("unknown channel falls back to messages", "messages", u.channel);
    }

    @Test public void aiFailureWithoutBodyHasAHelpfulText() throws Exception {
        NotifySpec f = j("{\"id\":\"f\",\"channel\":\"ai\",\"kind\":\"ai_fail\",\"title\":\"Не удалось получить ответ\"}");
        assertEquals("Попробуйте ещё раз или выберите другую модель", f.displayText());
    }

    @Test public void limitsAndCleaning() throws Exception {
        StringBuilder big = new StringBuilder(); for (int i = 0; i < 5000; i++) big.append('я');
        NotifySpec s = j("{\"id\":\"" + big + "\",\"channel\":\"ai\",\"title\":\"" + big + "\",\"body\":\"Ответ готов\",\"preview\":\"" + big + "\"}");
        assertTrue(s.id.length() <= NotifySpec.MAX_ID); assertTrue(s.title.length() <= NotifySpec.MAX_TITLE); assertTrue(s.preview.length() <= NotifySpec.MAX_PREVIEW);
        assertTrue(s.displayTitle().length() <= NotifySpec.MAX_TITLE);
        NotifySpec t = j("{\"title\":\"a\\u0000b\\u0007c\",\"body\":\"x\",\"ts\":-5}");
        assertEquals("a b c", t.title); assertEquals(0, t.whenMs);
    }

    @Test public void actionsAreCappedAndMustHaveTitleAndUrl() throws Exception {
        NotifySpec s = j("{\"title\":\"T\",\"actions\":[{\"title\":\"Открыть\",\"url\":\"/a\"},{\"title\":\"\",\"url\":\"/b\"},{\"title\":\"Два\",\"url\":\"/c\"},{\"title\":\"Три\",\"url\":\"/d\"}]}");
        assertEquals(2, s.actions.size()); assertEquals("/a", s.actions.get(0)[1]); assertEquals("Два", s.actions.get(1)[0]);
    }

    @Test public void fcmDataMapIsParsedLikeTheBridgeJson() {
        Map<String, String> d = new HashMap<>();
        d.put("id", "ai:1:2"); d.put("channel", "ai"); d.put("url", "/?chat=1"); d.put("model", "GPT"); d.put("preview", "Привет"); d.put("ts", "1760000000000");
        d.put("fg", "1"); d.put("actions", "[{\"title\":\"Чат\",\"url\":\"/?chat=1\"}]");
        NotifySpec s = NotifySpec.fromMap(d, "Чат", "Ответ готов");
        assertFalse("fg=1 shows even while the app is open", s.onlyWhenBackground);
        assertEquals("Ответ готов · GPT", s.displayTitle()); assertEquals("Привет", s.displayText()); assertEquals(1760000000000L, s.whenMs); assertEquals(1, s.actions.size());
        d.put("ts", "bad"); d.put("actions", "not json"); d.remove("fg");
        NotifySpec b = NotifySpec.fromMap(d, "Чат", "Ответ готов");
        assertTrue(b.onlyWhenBackground); assertEquals(0, b.whenMs); assertEquals(0, b.actions.size());
    }

    @Test public void iconHostIsLimitedToTheSite() {
        assertTrue(NotifySpec.iconAllowed("https://vvvion.space/a.png"));
        assertTrue(NotifySpec.iconAllowed("https://cdn.vvvion.space/a.png"));
        assertFalse(NotifySpec.iconAllowed("http://vvvion.space/a.png"));
        assertFalse(NotifySpec.iconAllowed("https://vvvion.space.evil.com/a.png"));
        assertFalse(NotifySpec.iconAllowed("https://evil.com/vvvion.space"));
        assertFalse(NotifySpec.iconAllowed("https://vvvion.space@evil.com/a.png"));
        assertFalse(NotifySpec.iconAllowed("file:///etc/passwd"));
        assertFalse(NotifySpec.iconAllowed(""));
        assertFalse(NotifySpec.iconAllowed(null));
    }

    @Test public void pluralForms() {
        assertEquals("уведомление", NotifySpec.plural(1)); assertEquals("уведомления", NotifySpec.plural(3)); assertEquals("уведомлений", NotifySpec.plural(5));
        assertEquals("уведомлений", NotifySpec.plural(11)); assertEquals("уведомление", NotifySpec.plural(21)); assertEquals("уведомлений", NotifySpec.plural(14));
    }
    @Test public void calendarReminderKeepsChannelTitleBodyAndDeepLink() throws Exception {
        String url = "/?place=services&svc=calendar&event=AbCd1234";
        JSONObject payload = new JSONObject();
        payload.put("id", "cal:AbCd1234:1795600000000"); payload.put("channel", "calendar");
        payload.put("kind", "info"); payload.put("title", "Встреча");
        payload.put("body", "через 15 мин · сегодня 15:00"); payload.put("url", url);
        NotifySpec s = NotifySpec.fromJson(payload);
        assertEquals("calendar", s.channel); assertEquals("info", s.kind);
        assertEquals("Встреча", s.displayTitle());
        assertEquals("через 15 мин · сегодня 15:00", s.displayText());
        assertEquals(url, s.url); assertEquals("vv.group.calendar", s.groupKey());
    }

    @Test public void calendarFcmMapPreservesActionTimestampAndPayload() {
        Map<String, String> data = new HashMap<>();
        String url = "/?place=services&svc=calendar&event=AbCd1234";
        data.put("id", "cal:AbCd1234:1795600000000"); data.put("channel", "calendar");
        data.put("kind", "info"); data.put("title", "Встреча"); data.put("body", "через 15 мин");
        data.put("url", url); data.put("ts", "1795600000000");
        data.put("actions", "[{\"title\":\"Открыть\",\"url\":\"" + url + "\"}]");
        NotifySpec s = NotifySpec.fromMap(data, null, null);
        assertEquals("calendar", s.channel); assertEquals("Встреча", s.displayTitle());
        assertEquals("через 15 мин", s.displayText()); assertEquals(url, s.url);
        assertEquals(1795600000000L, s.whenMs); assertEquals(url, s.actions.get(0)[1]);
        assertEquals("messages", NotifySpec.normalizeChannel("unknown"));
    }

    @Test public void serverSecurityAlertsSurviveForegroundAndOtherKindsKeepTheirPolicy() {
        Map<String, String> data = new HashMap<>();
        data.put("channel", "security");
        assertFalse(NotifySpec.fromMap(data, "Security alert", "Review sign-in").onlyWhenBackground);
        for (String channel : new String[] {"messages", "ai", "money", "system", "calendar", "subs"}) {
            data.put("channel", channel);
            assertEquals(channel, NotifySpec.fromMap(data, "Title", "Text").channel);
            assertTrue(channel, NotifySpec.fromMap(data, "Title", "Text").onlyWhenBackground);
        }
    }

    @Test public void lastCharactersDistinguishValidLongReplyIds() throws Exception {
        String prefix = "ai:" + "a".repeat(77) + ":" + "b".repeat(36);
        NotifySpec first = j("{\"id\":\"" + prefix + "1\"}");
        NotifySpec second = j("{\"id\":\"" + prefix + "2\"}");
        assertEquals(prefix + "1", first.id);
        assertNotEquals(first.id, second.id);
    }

    @Test public void modelOnlyReplyUsesLocalizedPlaceholderWithoutClipboardAction() {
        Map<String, String> data = new HashMap<>();
        data.put("channel", "ai");
        data.put("model", "Model");
        data.put("kind", "ai_ready");
        NotifySpec s = NotifySpec.fromMap(data, null, "Reply ready");
        assertEquals("ai_ready", s.kind);
        assertEquals("Ответ готов · Model", s.displayTitle());
        assertEquals("", s.copyText());
        assertEquals("a…", NotifySpec.clip("a😀xy", 3));
    }

}

